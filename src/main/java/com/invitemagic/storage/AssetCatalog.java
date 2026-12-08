package com.invitemagic.storage;

import com.invitemagic.invitation.*;
import jakarta.persistence.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Qualifier;
import java.util.*;

@Service
public class AssetCatalog {
    private final AssetVersionRepository versions;
    private final InvitationRepository invitations;
    private final AssetStorageProperties policy;
    private final Clock clock;
    @PersistenceContext private EntityManager em;
    public AssetCatalog(AssetVersionRepository versions,InvitationRepository invitations,AssetStorageProperties policy,@Qualifier("generationClock") Clock clock){this.versions=versions;this.invitations=invitations;this.policy=policy;this.clock=clock;}
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void prepare(String version,Long invitation,Long customer,Long operation,long bytes,String source){
        // Serialize quota reservations for this customer; downloads never consult or enforce quotas.
        em.find(com.invitemagic.customer.Customer.class,customer,LockModeType.PESSIMISTIC_WRITE);
        var existing=versions.findById(version);
        if(existing.isPresent()){
            var v=versions.lock(version).orElseThrow();
            em.refresh(v,LockModeType.PESSIMISTIC_WRITE);
            if(!Objects.equals(v.getInvitationId(),invitation)||!Objects.equals(v.getCustomerId(),customer)||v.getState().equals("DELETING")||v.getState().equals("DELETED"))throw new ResponseStatusException(HttpStatus.CONFLICT,"Asset version cannot be reused");
            if(v.getReservedBytes()!=bytes)throw new ResponseStatusException(HttpStatus.CONFLICT,"Asset reservation size changed");
            if(v.getState().equals("RETIRED"))v.preparing();return;
        }
        if(policy.customerQuotaBytes()>0&&bytes>policy.customerQuotaBytes()-versions.usedBytes(customer))throw new ResponseStatusException(HttpStatus.CONFLICT,"Managed asset quota reached");
        versions.saveAndFlush(new AssetVersion(version,invitation,customer,operation,bytes,source,clock.instant()));
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publish(Invitation invitation,StoredAssetPair pair){
        var version=versions.lock(pair.version()).orElseThrow();
        em.refresh(version,LockModeType.PESSIMISTIC_WRITE);
        if(!Objects.equals(version.getInvitationId(),invitation.getId())||!Objects.equals(version.getCustomerId(),invitation.getEvent().getCustomer().getId())||version.getState().equals("DELETING")||version.getState().equals("DELETED"))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Asset version is unavailable for publication");
        Set<String> old=new TreeSet<>();
        try{if(invitation.getPngKey()!=null)old.add(AssetKey.parse(invitation.getPngKey()).version());if(invitation.getPdfKey()!=null)old.add(AssetKey.parse(invitation.getPdfKey()).version());}
        catch(java.io.IOException e){throw new IllegalStateException("Invalid stored asset reference",e);}
        version.published(pair.png(),pair.pdf());
        invitation.setAssetKeys(pair.png().key(),pair.pdf().key());invitations.flush();
        for(String id:old)if(!id.equals(pair.version())&&!referenced(id))versions.lock(id).ifPresent(v->v.retired(clock.instant()));
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void stored(StoredAssetPair pair){versions.lock(pair.version()).orElseThrow().stored(pair.png(),pair.pdf());}
    @Transactional(propagation=Propagation.MANDATORY,readOnly=true)
    public StoredAssetPair prepared(String version){var v=versions.findById(version).orElseThrow();return new StoredAssetPair(version,v.metadata(AssetKind.PNG),v.metadata(AssetKind.PDF));}
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void abandon(String version){versions.lock(version).ifPresent(v->{if(v.getState().equals("PREPARING")&&v.getGenerationOperationId()==null&&!referenced(version))v.retired(clock.instant());});}
    @Transactional(readOnly=true)
    public AssetMetadata metadata(String key)throws java.io.IOException {
        var parsed=AssetKey.parse(key);var v=versions.findById(parsed.version()).orElseThrow(()->new java.io.IOException("Missing asset metadata"));
        if(!v.getState().equals("PUBLISHED")&&!v.getState().equals("RETIRED"))throw new java.io.IOException("Asset version is unavailable");
        return v.metadata(parsed.kind());
    }
    @Transactional(readOnly=true)
    public boolean referenced(String version){return invitations.existsByPngKeyOrPdfKey(AssetKey.of(version,AssetKind.PNG),AssetKey.of(version,AssetKind.PDF))
            || versions.countActiveWebsiteReferences(version)>0;}
}
