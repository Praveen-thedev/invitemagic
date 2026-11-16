package com.invitemagic.storage;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Explicit per-invitation operator backfill, deterministic and resumable. Originals are never changed/deleted. */
@Service
public class StorageMigration {
    public record Plan(Long invitation,String result,String version,long bytes){}
    private record Verified(StorageInvitationSnapshot snapshot,String version,AssetMetadata png,AssetMetadata pdf){}
    private final StorageMetadataReader reader;private final LegacyAssetResolver legacy;private final InvitationAssetStore store;
    private final AssetCatalog catalog;private final AssetPublication publication;private final StorageMigrationTransactions transactions;private final AssetStorageProperties policy;
    public StorageMigration(StorageMetadataReader reader,LegacyAssetResolver legacy,InvitationAssetStore store,AssetCatalog catalog,AssetPublication publication,StorageMigrationTransactions transactions,AssetStorageProperties policy){this.reader=reader;this.legacy=legacy;this.store=store;this.catalog=catalog;this.publication=publication;this.transactions=transactions;this.policy=policy;}
    private Verified verify(Long id)throws IOException {
        var row=reader.read(id);if(!row.state().equals("GENERATED"))throw new IOException("Pending/failed invitation is held, not backfilled");
        if(row.pngKey()!=null||row.pdfKey()!=null){
            if(row.pngKey()==null||row.pdfKey()==null)throw new IOException("Mixed incomplete key pair requires review");
            var png=catalog.metadata(row.pngKey());var pdf=catalog.metadata(row.pdfKey());
            if(!store.stat(png.key()).equals(png)||!store.stat(pdf.key()).equals(pdf))throw new IOException("Migrated assets failed integrity verification");
            return new Verified(row,png.version(),png,pdf);
        }
        byte[] png=legacy.read(row.pngPath(),AssetKind.PNG),pdf=legacy.read(row.pdfPath(),AssetKind.PDF);
        String imageHash=AssetContent.sha256(png),pdfHash=AssetContent.sha256(pdf);
        String version=UUID.nameUUIDFromBytes(("legacy-backfill-v1:"+id+":"+imageHash+":"+pdfHash).getBytes(StandardCharsets.UTF_8)).toString();
        return new Verified(row,version,new AssetMetadata(AssetKey.of(version,AssetKind.PNG),version,AssetKind.PNG,png.length,imageHash),
                new AssetMetadata(AssetKey.of(version,AssetKind.PDF),version,AssetKind.PDF,pdf.length,pdfHash));
    }
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public Plan dryRun(Long id)throws IOException {var v=verify(id);return new Plan(id,v.snapshot().pngKey()==null?"COPY_AND_GUARDED_BACKFILL":"ALREADY_MIGRATED_VALID",v.version(),v.png().length()+v.pdf().length());}
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public Plan apply(Long id,String approval)throws IOException {
        if(!policy.migrationEnabled())throw new IllegalStateException("Storage backfill is disabled; explicit approved configuration is required");
        if(approval==null||!approval.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,99}"))throw new IllegalArgumentException("A non-sensitive approval reference is required");
        var v=verify(id);if(v.snapshot().pngKey()!=null)return new Plan(id,"ALREADY_MIGRATED_VALID",v.version(),v.png().length()+v.pdf().length());
        try{
            var copied=publication.prepare(id,v.snapshot().customer(),null,v.version(),legacy.path(v.snapshot().pngPath()),legacy.path(v.snapshot().pdfPath()));
            if(!copied.png().equals(v.png())||!copied.pdf().equals(v.pdf()))throw new IOException("Source changed during migration copy");
            transactions.commit(v.snapshot(),copied,approval);
            return new Plan(id,"MIGRATED_ORIGINALS_RETAINED",v.version(),v.png().length()+v.pdf().length());
        }catch(IOException|RuntimeException failure){try{catalog.abandon(v.version());}catch(RuntimeException ignored){}throw failure;}
    }
}
