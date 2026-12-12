package com.invitemagic.invitation.generation;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.invitation.dto.*;
import com.invitemagic.rendering.InvitationRenderer;
import com.invitemagic.personalization.Personalization.Art;
import com.invitemagic.template.TemplateService;
import jakarta.validation.Validator;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.Clock;
import java.util.Set;
import java.util.concurrent.*;

@Service
public class InvitationGenerationService {
    private static final Logger log=LoggerFactory.getLogger(InvitationGenerationService.class);
    private final CurrentCustomer current;
    private final TemplateService templates;
    private final GenerationTransactions transactions;
    private final GenerationFiles files;
    private final InvitationRenderer renderer;
    private final GenerationHeartbeat heartbeat;
    private final GenerationPublisher publisher;
    private final GenerationProperties policy;
    private final Clock clock;
    private final Validator validator;
    private final com.invitemagic.billing.ProjectAccess access;
    private final Semaphore renders;
    private final Set<Long> localRenders=ConcurrentHashMap.newKeySet();
    public InvitationGenerationService(CurrentCustomer current,TemplateService templates,GenerationTransactions transactions,
            GenerationFiles files,InvitationRenderer renderer,GenerationHeartbeat heartbeat,GenerationPublisher publisher,GenerationProperties policy,
            @Qualifier("generationClock") Clock clock,Validator validator,com.invitemagic.billing.ProjectAccess access) {
        this.current=current; this.templates=templates; this.transactions=transactions; this.files=files;
        this.renderer=renderer; this.heartbeat=heartbeat; this.publisher=publisher; this.policy=policy; this.clock=clock; this.validator=validator;
        renders=new Semaphore(policy.maxConcurrentRenders());
        this.access=access;
    }
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public InvitationResponse create(CreateInvitationRequest request,String key) {
        return create(request,key,null);
    }

    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public InvitationResponse create(CreateInvitationRequest request,String key,Art art) {
        return createInternal(request,key,art,null);
    }

    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public InvitationResponse createStudio(CreateInvitationRequest request,String key,Art art,java.util.UUID draft) {
        return createInternal(request,key,art,java.util.Objects.requireNonNull(draft));
    }

    private InvitationResponse createInternal(CreateInvitationRequest request,String key,Art art,java.util.UUID draft) {
        Long customer=current.customerId();
        if (!validator.validate(request).isEmpty()) throw error(400,"Invalid invitation request");
        String keyHash=GenerationRequest.keyHash(key,policy.requireKey());
        GenerationRequest data=GenerationRequest.of(request,art==null?null:art.design());
        boolean paidStudio=draft!=null && access.draft(draft).required();
        String fingerprint=paidStudio?data.projectFingerprint(draft):data.fingerprint();
        var prior=transactions.inspect(customer,keyHash,fingerprint);
        if (prior!=null && (prior.state().equals("GENERATED") || localRenders.contains(prior.operationId())
                || (prior.state().equals("PROCESSING") && prior.leaseUntil().isAfter(clock.instant())))) return response(prior);
        boolean protectedProject=access.newProjectsRequirePayment();
        if(draft!=null) {
            access.requireDraft(draft,com.invitemagic.billing.ProjectAccess.requirements(data.code(),false,art!=null));
            protectedProject=paidStudio;
        } else if(prior==null) access.requireLegacyCard(data.code());
        if (!renders.tryAcquire()) throw error(503,"Invitation generation capacity reached; retry with the same key");
        GenerationTransactions.Snapshot claim=null;
        try {
            // Availability may transcode a sample once. It must occur outside transaction A.
            Long template=templates.requireAvailableActiveTemplate(data.code()).getId();
            renderer.preflightLayout(data.renderEvent(),data.code(),data.language(),data.design());
            GenerationTransactions.Claim reservation=null;
            for (int attempt=0;attempt<3;attempt++) {
                try { reservation=transactions.claim(customer,keyHash,fingerprint,data,template,draft,protectedProject); break; }
                catch (DataIntegrityViolationException | ConcurrencyFailureException | jakarta.persistence.LockTimeoutException | jakarta.persistence.PessimisticLockException e) {
                    if (attempt==2) throw error(503,"Creation reservation is busy; retry with the same key");
                }
            }
            if (!reservation.acquired()) {
                if (reservation.snapshot().state().equals("FAILED")) throw error(409,"Creation attempt limit reached; contact support");
                return response(reservation.snapshot());
            }
            claim=reservation.snapshot();
            localRenders.add(claim.operationId());
            GenerationFiles.Pair pair;
            try (var lease=heartbeat.track(customer,claim)) {
                pair=recoverReady(claim.invitationId(),reservation.previousToken());
                if (pair==null) {
                    var stage=files.stage(claim.invitationId(),claim.token());
                    var generated=art==null?renderer.render(data.renderEvent(),claim.invitationId(),data.code(),stage,claim.language())
                            :renderer.render(data.renderEvent(),claim.invitationId(),data.code(),stage,claim.language(),art);
                    files.validate(claim.invitationId(),stage,generated);
                    pair=files.ready(claim.invitationId(),claim.token(),stage);
                }
                // From this point, never delete assets on an exception: commit may have succeeded.
                try { return response(publisher.publish(customer,claim,pair)); }
                catch (RuntimeException commitFailure) {
                    try {
                        var durable=transactions.inspect(customer,keyHash,fingerprint);
                        if (durable!=null && durable.state().equals("GENERATED")) return response(durable);
                    } catch (RuntimeException unavailable) { /* preserve outcome as uncertain */ }
                    log.warn("event=generation_publish_uncertain operationId={}",claim.operationId());
                    throw new PublicationUncertain();
                }
            } catch (PublicationUncertain e) {
                throw error(503,"Generation outcome is being reconciled; retry with the same key");
            } catch (Exception renderFailure) {
                try { transactions.failed(customer,claim); }
                catch (RuntimeException unavailable) { log.warn("event=generation_failure_state_uncertain operationId={}",claim.operationId()); }
                // Stage/ready directories are retained for bounded dry-run reconciliation, not blindly deleted.
                log.warn("event=generation_render_failed operationId={}",claim.operationId());
                throw error(503,"Invitation generation failed; retry with the same key after backoff");
            }
        } finally {
            if (claim!=null) localRenders.remove(claim.operationId());
            renders.release();
        }
    }
    private GenerationFiles.Pair recoverReady(Long invitation,String previous) {
        if (previous==null) return null;
        try { return files.validateReady(invitation,previous); }
        catch (Exception invalidOrMissing) { return null; }
    }
    static InvitationResponse response(GenerationTransactions.Snapshot state) {
        boolean ready=state.state().equals("GENERATED");
        String base="/api/v1/invitations/"+state.invitationId();
        return new InvitationResponse(state.invitationId(),ready?"GENERATED":"PROCESSING",ready?base+"/image":null,ready?base+"/pdf":null);
    }
    private static class PublicationUncertain extends RuntimeException {}
    private static ResponseStatusException error(int status,String reason) { return new ResponseStatusException(HttpStatus.valueOf(status),reason); }
}
