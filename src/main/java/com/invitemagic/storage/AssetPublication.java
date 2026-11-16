package com.invitemagic.storage;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.io.IOException;
import java.nio.file.*;

/** Reserve metadata first, copy/force both objects outside transactions, then hand a verified pair to the DB publisher. */
@Service
public class AssetPublication {
    private final InvitationAssetStore store;
    private final AssetCatalog catalog;
    public AssetPublication(InvitationAssetStore store,AssetCatalog catalog){this.store=store;this.catalog=catalog;}
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public StoredAssetPair prepare(Long invitation,Long customer,Long operation,String version,Path png,Path pdf)throws IOException {
        long bytes=Math.addExact(Files.size(png),Files.size(pdf));
        catalog.prepare(version,invitation,customer,operation,bytes,png.getParent().toString());
        try{
            var image=store.putImmutable(AssetKey.of(version,AssetKind.PNG),png,AssetKind.PNG);
            var document=store.putImmutable(AssetKey.of(version,AssetKind.PDF),pdf,AssetKind.PDF);
            if(!store.stat(image.key()).equals(image)||!store.stat(document.key()).equals(document))throw new IOException("Asset copy verification failed");
            var pair=new StoredAssetPair(version,image,document);catalog.stored(pair);return pair;
        }catch(IOException|RuntimeException failure){try{catalog.abandon(version);}catch(RuntimeException ignored){}throw failure;}
    }
}
