package com.invitemagic.cinematic;

import com.invitemagic.personalization.Personalization;
import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.billing.ProjectEntitlements;
import com.invitemagic.billing.BillingSettings.Feature;
import com.invitemagic.invitation.InvitationRepository;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static com.invitemagic.cinematic.VideoDtos.*;

@Service
class VideoAdmission {
    private final CurrentCustomer current;
    private final InvitationRepository invitations;
    private final VideoJobStore jobs;
    private final VideoPlans plans;
    private final VideoSnapshotCodec codec;
    private final VideoProperties limits;
    private final VideoTools tools;
    private final ProjectEntitlements entitlements;

    VideoAdmission(CurrentCustomer current,InvitationRepository invitations,VideoJobStore jobs,
            VideoPlans plans,VideoSnapshotCodec codec,VideoProperties limits,VideoTools tools, ProjectEntitlements entitlements) {
        this.current=current;
        this.invitations=invitations;
        this.jobs=jobs;
        this.plans=plans;
        this.codec=codec;
        this.limits=limits;
        this.tools=tools;
        this.entitlements=entitlements;
    }

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    Job submit(long invitation,String key,Submit raw) {
        return submitWithSnapshot(invitation,key,()->raw);
    }

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    Job submitWithSnapshot(long invitation,String key,Supplier<Submit> input) {
        return submitWithSnapshot(invitation,key,input,null);
    }

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    Job submitWithSnapshot(long invitation,String key,Supplier<Submit> input,Personalization.Design design) {
        if(key==null || !key.matches("[A-Za-z0-9._-]{1,100}")) {
            throw error(HttpStatus.BAD_REQUEST,"Invalid video idempotency key");
        }
        // The locking read precedes the first consistent read used by the admission counts.
        jobs.lockAdmission();
        long customer=owner(invitation);
        entitlements.requireInvitation(invitation, customer, Feature.VIDEO);
        var request=codec.normalize(input.get());
        String hash=codec.requestHash(request);
        if(design!=null) hash=VideoSnapshotCodec.digest((hash+":"+Personalization.fingerprint(design))
                .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        var existing=jobs.existing(invitation,customer,key);
        if(existing.isPresent()) {
            var prior=existing.get();
            if(!prior.hash().equals(hash)) {
                throw error(HttpStatus.CONFLICT,"Video idempotency key was used for a different request");
            }
            return found(invitation,customer,prior.id()).job();
        }
        if(!tools.available()) throw error(HttpStatus.SERVICE_UNAVAILABLE,"Cinematic video renderer is unavailable");
        if(jobs.active()>=limits.queueLimit() || jobs.activeFor(customer)>=limits.ownerLimit()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Cinematic video queue limit reached") {
                @Override public HttpHeaders getHeaders() {
                    var headers=new HttpHeaders();
                    headers.set(HttpHeaders.RETRY_AFTER,"15");
                    return headers;
                }
            };
        }
        var snapshot=plans.capture(invitation,request,limits.maxSeconds(),design);
        String id=UUID.randomUUID().toString();
        jobs.insert(invitation,customer,key,hash,id,UUID.randomUUID().toString(),snapshot,codec.encode(snapshot));
        return found(invitation,customer,id).job();
    }

    @Transactional(readOnly=true)
    History history(long invitation,int page,int size) {
        if(page<0 || page>1000 || size<1 || size>20) throw error(HttpStatus.BAD_REQUEST,"Invalid video history page");
        long customer=owner(invitation);
        var rows=jobs.history(invitation,customer,page,size);
        return new History(tools.available(),rows.stream().limit(size).map(VideoJobStore.View::job).toList(),rows.size()>size);
    }

    @Transactional(readOnly=true)
    Job get(long invitation,String id) { return found(invitation,owner(invitation),id).job(); }

    @Transactional
    Job cancel(long invitation,String id) {
        long customer=owner(invitation);
        validate(id);
        var state=jobs.lockJob(invitation,customer,id).orElseThrow(VideoAdmission::notFound);
        if(state==Status.COMPLETED || state==Status.FAILED) {
            throw error(HttpStatus.CONFLICT,"Finished video jobs cannot be cancelled");
        }
        jobs.cancel(id,state);
        return found(invitation,customer,id).job();
    }

    @Transactional(readOnly=true)
    VideoJobStore.StoredVideo content(long invitation,String id) {
        long customer = owner(invitation);
        entitlements.requireInvitation(invitation, customer, Feature.VIDEO);
        var view=found(invitation,customer,id);
        if(view.job().status()!=Status.COMPLETED || view.stored()==null) throw notFound();
        return view.stored();
    }

    private VideoJobStore.View found(long invitation,long customer,String id) {
        validate(id);
        return jobs.find(invitation,customer,id).orElseThrow(VideoAdmission::notFound);
    }

    private long owner(long invitation) {
        long customer=current.customerId();
        invitations.findByIdAndEventCustomerId(invitation,customer).orElseThrow(()->current.notFound(invitation));
        return customer;
    }

    static boolean uuid(String id) {
        return id!=null && id.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    }

    private static void validate(String id) { if(!uuid(id)) throw notFound(); }
    private static ResponseStatusException notFound() { return error(HttpStatus.NOT_FOUND,"Cinematic video job not found"); }
    private static ResponseStatusException error(HttpStatus status,String reason) { return new ResponseStatusException(status,reason); }
}
