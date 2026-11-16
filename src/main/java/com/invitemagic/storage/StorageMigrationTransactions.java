package com.invitemagic.storage;

import com.invitemagic.invitation.InvitationRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.Clock;

@Service
public class StorageMigrationTransactions {
    private final InvitationRepository invitations;private final AssetCatalog catalog;private final AssetMaintenanceAuditRepository audit;private final Clock clock;
    public StorageMigrationTransactions(InvitationRepository invitations,AssetCatalog catalog,AssetMaintenanceAuditRepository audit,@Qualifier("generationClock") Clock clock){this.invitations=invitations;this.catalog=catalog;this.audit=audit;this.clock=clock;}
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void commit(StorageInvitationSnapshot expected,StoredAssetPair assets,String approval){
        var current=invitations.findOwnedForUpdate(expected.id(),expected.customer()).orElseThrow();
        if(!StorageInvitationSnapshot.of(current).equals(expected))throw new ResponseStatusException(HttpStatus.CONFLICT,"Invitation changed during asset migration; re-inventory before retry");
        catalog.publish(current,assets);
        audit.save(new AssetMaintenanceAudit(assets.version(),"MIGRATED",approval,0,clock.instant()));
    }
}
