package com.invitemagic.invitation.generation;

import com.invitemagic.customer.CustomerRepository;
import com.invitemagic.event.*;
import com.invitemagic.invitation.*;
import com.invitemagic.template.InvitationTemplateRepository;
import jakarta.persistence.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.Path;
import java.time.*;
import com.invitemagic.storage.AssetCatalog;
import com.invitemagic.rendering.CardLanguage;

@Service
public class GenerationTransactions {
    public record Snapshot(Long operationId,Long invitationId,String state,String token,int attempts,Instant leaseUntil,Instant retryAfter,CardLanguage language) {}
    public record Claim(Snapshot snapshot,boolean acquired,String previousToken) {}
    private final GenerationOperationRepository operations;
    private final InvitationRepository invitations;
    private final WeddingEventRepository events;
    private final CustomerRepository customers;
    private final InvitationTemplateRepository templates;
    private final GenerationProperties policy;
    private final Clock clock;
    private final AssetCatalog assets;
    private final com.invitemagic.personalization.InvitationPersonalizations personalizations;
    private final com.invitemagic.billing.ProjectAccess access;
    @PersistenceContext private EntityManager em;
    public GenerationTransactions(GenerationOperationRepository operations,InvitationRepository invitations,
            WeddingEventRepository events,CustomerRepository customers,InvitationTemplateRepository templates,
            GenerationProperties policy,@Qualifier("generationClock") Clock clock,AssetCatalog assets,
            com.invitemagic.personalization.InvitationPersonalizations personalizations,com.invitemagic.billing.ProjectAccess access) {
        this.operations=operations; this.invitations=invitations; this.events=events; this.customers=customers;
        this.templates=templates; this.policy=policy; this.clock=clock;this.assets=assets;
        this.personalizations=personalizations;
        this.access=access;
    }
    private Snapshot snapshot(GenerationOperation op) {
        return new Snapshot(op.getId(),op.getInvitation().getId(),op.getState(),op.getToken(),op.getAttempts(),op.getLeaseUntil(),op.getRetryAfter(),op.getInvitation().cardLanguage());
    }
    // MySQL DATETIME(6) cannot round a zero-backoff deadline into the future.
    private Instant now() { return clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS); }
    private void samePayload(GenerationOperation op,String fingerprint) {
        if (!op.getFingerprint().equals(fingerprint)) throw error(409,"Idempotency key was already used for different invitation data");
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW,readOnly=true)
    public Snapshot inspect(Long customer,String key,String fingerprint) {
        return operations.findByCustomerIdAndKeyHash(customer,key).map(op->{samePayload(op,fingerprint); return snapshot(op);}).orElse(null);
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public Claim claim(Long customer,String key,String fingerprint,GenerationRequest request,Long expectedTemplate) {
        return claim(customer,key,fingerprint,request,expectedTemplate,null,false);
    }

    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public Claim claim(Long customer,String key,String fingerprint,GenerationRequest request,Long expectedTemplate,java.util.UUID draft,boolean protectedProject) {
        Instant now=now();
        var existing=operations.findByCustomerIdAndKeyHash(customer,key);
        if (existing.isPresent()) {
            GenerationOperation op=existing.get();
            em.refresh(op,LockModeType.PESSIMISTIC_WRITE,java.util.Map.of("jakarta.persistence.lock.timeout",0)); // avoid an earlier repeatable-read snapshot
            samePayload(op,fingerprint);
            if (op.getState().equals("GENERATED") || (op.getState().equals("PROCESSING") && op.getLeaseUntil().isAfter(now)))
                return new Claim(snapshot(op),false,null);
            if (op.getAttempts()>=policy.maxAttempts()) {
                op.exhausted(now);
                return new Claim(snapshot(op),false,null);
            }
            if (op.getRetryAfter()!=null && op.getRetryAfter().isAfter(now)) throw error(503,"Creation retry backoff is active; retry with the same key later");
            activeTemplate(request.code(),expectedTemplate);
            if (!op.getInvitation().getTemplate().getId().equals(expectedTemplate)) throw error(409,"Reserved template identity changed; contact support");
            String previous=op.getToken();
            op.claim(now,policy.leaseSeconds());
            return new Claim(snapshot(op),true,previous);
        }
        var template=activeTemplate(request.code(),expectedTemplate);
        var event=events.save(new WeddingEvent(customers.getReferenceById(customer),request.bride(),request.groom(),request.date(),request.venue(),request.city()));
        var invitation=new Invitation(event,template,request.language()); invitation.setStatus("PROCESSING");
        invitations.saveAndFlush(invitation);
        access.protectInvitation(invitation.getId(),draft,protectedProject);
        personalizations.attach(invitation.getId(),request.design());
        var op=operations.saveAndFlush(new GenerationOperation(customer,key,fingerprint,invitation,now,policy.leaseSeconds()));
        return new Claim(snapshot(op),true,null);
    }
    private com.invitemagic.template.InvitationTemplate activeTemplate(String code,Long expectedId) {
        var template=templates.findByTemplateCodeAndActiveTrue(code).orElseThrow(()->error(400,"Invalid or inactive template"));
        if (!template.getId().equals(expectedId)) throw error(409,"Template changed; retry creation");
        return template;
    }
    private GenerationOperation ownedAttempt(Long customer,Snapshot claim) {
        var op=operations.lockById(claim.operationId()).orElseThrow(()->error(404,"Creation not found"));
        if (!op.getCustomerId().equals(customer) || !op.getInvitation().getEvent().getCustomer().getId().equals(customer)) throw error(404,"Creation not found");
        if (!op.getToken().equals(claim.token()) || !op.getState().equals("PROCESSING")) throw error(409,"Creation attempt is no longer current");
        return op;
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void heartbeat(Long customer,Snapshot claim) {
        var op=ownedAttempt(customer,claim);
        // Never resurrect an expired lease; a claimant may already have fenced this attempt.
        if (!op.getLeaseUntil().isAfter(now())) throw error(409,"Creation lease expired");
        op.renew(now(),policy.leaseSeconds());
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public Snapshot publish(Long customer,Snapshot claim,Path png,Path pdf) {
        var op=ownedAttempt(customer,claim);
        if (!op.getLeaseUntil().isAfter(now())) throw error(409,"Creation lease expired");
        var invitation=invitations.findOwnedForUpdate(claim.invitationId(),customer).orElseThrow(()->error(404,"Invitation not found"));
        if (!invitation.getStatus().equals("PROCESSING")) throw error(409,"Invitation is no longer processing");
        activeTemplate(invitation.getTemplate().getTemplateCode(),invitation.getTemplate().getId());
        assets.publish(invitation,assets.prepared(GenerationFiles.versionOf(png.getParent())));invitation.setStatus("GENERATED");
        op.complete(now());
        invitations.flush(); operations.flush();
        return snapshot(op);
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void failed(Long customer,Snapshot claim) {
        var op=ownedAttempt(customer,claim);
        op.fail(now(),Math.min(300,policy.retryBackoffSeconds()*op.getAttempts()));
    }
    private static ResponseStatusException error(int code,String reason) { return new ResponseStatusException(HttpStatus.valueOf(code),reason); }
}
