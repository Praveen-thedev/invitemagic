package com.invitemagic.storage;

import com.invitemagic.invitation.generation.GenerationOperationRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;

@Service
public class AssetRetentionTransactions {
    public record Decision(String version,String reason,boolean candidate,long ageSeconds,long bytes){}
    private final AssetVersionRepository versions;private final AssetCatalog catalog;private final GenerationOperationRepository operations;
    private final AssetMaintenanceAuditRepository audit;private final AssetStorageProperties policy;private final Clock clock;
    public AssetRetentionTransactions(AssetVersionRepository versions,AssetCatalog catalog,GenerationOperationRepository operations,
            AssetMaintenanceAuditRepository audit,AssetStorageProperties policy,@Qualifier("generationClock") Clock clock){this.versions=versions;this.catalog=catalog;this.operations=operations;this.audit=audit;this.policy=policy;this.clock=clock;}
    private Decision classify(AssetVersion v){
        long age=Math.max(0,Duration.between(v.getRetiredAt()==null?v.getCreatedAt():v.getRetiredAt(),clock.instant()).getSeconds());
        String reason;
        if(catalog.referenced(v.getId()))reason="REFERENCED";
        else if(v.getGenerationOperationId()!=null&&operations.findById(v.getGenerationOperationId()).map(op->!op.getState().equals("GENERATED")).orElse(true))reason="PENDING_OR_AMBIGUOUS";
        else if(v.getState().equals("PREPARING"))reason="PREPARING_HOLD";
        else if(v.getState().equals("DELETED"))reason="ALREADY_DELETED";
        else if(v.getState().equals("DELETING"))reason="RESUME_DELETE";
        else if(!v.getState().equals("RETIRED"))reason="UNRETIRED_HOLD";
        else if(age<policy.retentionSeconds())reason="RETENTION_GRACE";
        else reason="AGED_UNREFERENCED";
        return new Decision(v.getId(),reason,reason.equals("AGED_UNREFERENCED")||reason.equals("RESUME_DELETE"),age,v.getReservedBytes());
    }
    @Transactional(readOnly=true)
    public Decision inspect(String version){return versions.findById(version).map(this::classify).orElse(new Decision(version,"UNKNOWN_UNMANAGED_HOLD",false,0,0));}
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public Decision claim(String version,String approval){
        // Lock is shared with every application publisher/backfill. No long file I/O in this transaction.
        var row=versions.lock(version);if(row.isEmpty()){
            audit.save(new AssetMaintenanceAudit(version,"SKIP_UNKNOWN_HOLD",approval,0,clock.instant()));
            return new Decision(version,"UNKNOWN_UNMANAGED_HOLD",false,0,0);
        }
        var result=classify(row.get());
        if(result.reason().equals("UNRETIRED_HOLD")){
            row.get().retired(clock.instant());
            audit.save(new AssetMaintenanceAudit(version,"RETENTION_STARTED",approval,0,clock.instant()));
            return new Decision(version,"RETENTION_STARTED",false,0,row.get().getReservedBytes());
        }
        audit.save(new AssetMaintenanceAudit(version,result.candidate()?"DELETE_CLAIM":"SKIP_"+result.reason(),approval,0,clock.instant()));
        if(result.candidate())row.get().deleting();return result;
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void outcome(String version,String approval,String action,long bytes){
        var row=versions.lock(version).orElseThrow();
        if(action.equals("DELETED")&&!catalog.referenced(version))row.deleted();
        audit.save(new AssetMaintenanceAudit(version,action,approval,bytes,clock.instant()));
    }
}
