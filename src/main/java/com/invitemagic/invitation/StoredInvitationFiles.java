package com.invitemagic.invitation;

import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.nio.file.*;
import java.io.IOException;
import com.invitemagic.storage.*;
import org.springframework.core.io.*;

@Component
public class StoredInvitationFiles {
    private final InvitationAssetStore store;
    private final AssetCatalog catalog;
    private final LegacyAssetResolver legacy;
    private final com.invitemagic.billing.ProjectAccess access;
    public StoredInvitationFiles(InvitationAssetStore store,AssetCatalog catalog,LegacyAssetResolver legacy,
            com.invitemagic.billing.ProjectAccess access){this.store=store;this.catalog=catalog;this.legacy=legacy;this.access=access;}
    public Path resolve(Invitation invitation,boolean pdf){return resolve(AssetReference.of(invitation),pdf);}
    public Path resolve(AssetReference reference,boolean pdf){
        try{
            ready(reference);
            String key=reference.key(pdf);
            if(key!=null){var expected=catalog.metadata(key);if(!store.stat(key).equals(expected))throw new IOException("Metadata mismatch");
                if(store instanceof LocalAssetStore local)return local.verifiedPath(key);throw new IOException("No local path for adapter");}
            legacy.read(reference.legacy(pdf),pdf?AssetKind.PDF:AssetKind.PNG);
            return legacy.path(reference.legacy(pdf));
        }catch(IOException|IllegalStateException e){throw unavailable();}
    }
    public AssetDownload download(AssetReference reference,boolean pdf){
        try{
            ready(reference);String key=reference.key(pdf);
            if(key!=null){var expected=catalog.metadata(key);var stream=store.open(key,expected);
                var request=org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
                if(request!=null)request.registerDestructionCallback("asset-stream-"+java.util.UUID.randomUUID(),()->{try{stream.close();}catch(IOException ignored){}},org.springframework.web.context.request.RequestAttributes.SCOPE_REQUEST);
                return new AssetDownload(new InputStreamResource(stream),expected.length());}
            byte[] bytes=legacy.read(reference.legacy(pdf),pdf?AssetKind.PDF:AssetKind.PNG);
            return new AssetDownload(new ByteArrayResource(bytes),bytes.length);
        }catch(IOException|IllegalStateException e){throw unavailable();}
    }
    private void ready(AssetReference reference)throws IOException{
        if(!"GENERATED".equals(reference.status()) || !access.allowsInvitation(reference.invitationId(),
                com.invitemagic.billing.BillingSettings.Capability.CARD)) throw new IOException("Asset is not ready");
    }
    private static ResponseStatusException unavailable(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"File is not available");}
}
