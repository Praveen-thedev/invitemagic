package com.invitemagic.storage;

import com.invitemagic.invitation.generation.GenerationReconciler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.data.domain.PageRequest;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Bounded, read-only classification. Does not mark, migrate, retire or delete anything. */
@Service
public class StorageInventory {
    public record Reference(Long invitation,AssetKind kind,String classification,long references,long bytes){}
    public record Version(String key,String classification,long bytes){}
    public record Report(List<Reference> references,List<Version> versions,List<String> looseObjects,GenerationReconciler.Report stages,long nextInvitation,String nextVersion,boolean bounded){}
    private final StorageMetadataReader reader;private final AssetVersionRepository versions;private final AssetCatalog catalog;private final InvitationAssetStore store;
    private final LegacyAssetResolver legacy;private final LocalAssetStore local;private final AssetStorageProperties policy;private final AssetRetentionTransactions retention;private final GenerationReconciler stages;
    public StorageInventory(StorageMetadataReader reader,AssetVersionRepository versions,AssetCatalog catalog,InvitationAssetStore store,LegacyAssetResolver legacy,LocalAssetStore local,AssetStorageProperties policy,AssetRetentionTransactions retention,GenerationReconciler stages){
        this.reader=reader;this.versions=versions;this.catalog=catalog;this.store=store;this.legacy=legacy;this.local=local;this.policy=policy;this.retention=retention;this.stages=stages;
    }
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public Report scan(long afterInvitation,String afterVersion)throws java.io.IOException {
        long start=System.nanoTime(),next=afterInvitation;String cursor=afterVersion==null?"":afterVersion;
        var refs=new ArrayList<Reference>();var blobs=new ArrayList<Version>();var loose=new ArrayList<String>();
        for(var row:reader.page(afterInvitation)){
            if(expired(start))break;next=row.id();
            for(var kind:AssetKind.values()){
                String key=kind==AssetKind.PNG?row.pngKey():row.pdfKey(),path=kind==AssetKind.PNG?row.pngPath():row.pdfPath();
                String classification;long bytes=0,count=0;
                if(key==null&&path==null)classification=row.state().equals("GENERATED")?"MISSING_REFERENCE":"PENDING_OR_FAILED";
                else try{
                    count=reader.references(key==null?path:key,key!=null);
                    if(key!=null){var expected=catalog.metadata(key);if(!store.stat(key).equals(expected))throw new java.io.IOException("Metadata mismatch");bytes=expected.length();classification="MIGRATED_VALID";}
                    else{bytes=legacy.read(path,kind).length;classification="LEGACY_VALID";}
                    if(count>1)classification+="_SHARED_REFERENCE";
                }catch(NoSuchFileException missing){classification="MISSING_FILE";}
                catch(Exception invalid){classification="INVALID_OR_CORRUPT";}
                refs.add(new Reference(row.id(),kind,classification,count,bytes));
            }
        }
        for(var version:versions.findByIdGreaterThanOrderByIdAsc(cursor,PageRequest.of(0,policy.batchSize()))){
            if(expired(start))break;cursor=version.getId();var classification=retention.inspect(cursor);
            blobs.add(new Version(AssetKey.of(cursor,AssetKind.PNG),classification.reason(),classification.bytes()));
        }
        // An explicitly bounded sample catches loose restored/unmanaged versions. Unknown objects are held, never auto-deleted.
        try(var directories=Files.newDirectoryStream(local.root().resolve("invitations"))){int seen=0;for(var dir:directories){
            if(expired(start)||seen++>=policy.batchSize())break;
            String name=dir.getFileName().toString();try{if(!UUID.fromString(name).toString().equals(name))continue;}catch(IllegalArgumentException invalid){continue;}
            if(!versions.existsById(name))loose.add(AssetKey.of(name,AssetKind.PNG)+":UNKNOWN_UNMANAGED_HOLD");
        }}
        return new Report(List.copyOf(refs),List.copyOf(blobs),List.copyOf(loose),stages.dryRun(),next,cursor,true);
    }
    private boolean expired(long start){return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)>=policy.scanMillis();}
}
