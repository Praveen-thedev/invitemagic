package com.invitemagic.invitation.generation;

import com.invitemagic.invitation.InvitationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.PageRequest;
import java.time.Instant;
import java.util.List;

@Service
public class GenerationReconciliationReader {
    private final GenerationOperationRepository operations;
    private final InvitationRepository invitations;
    private final com.invitemagic.storage.AssetVersionRepository assets;
    public GenerationReconciliationReader(GenerationOperationRepository operations,InvitationRepository invitations,com.invitemagic.storage.AssetVersionRepository assets) {
        this.operations=operations; this.invitations=invitations;this.assets=assets;
    }
    @Transactional(readOnly=true)
    public List<Long> stale(Instant now) {
        return operations.findByStateAndLeaseUntilBeforeOrderByIdAsc("PROCESSING",now,PageRequest.of(0,100)).stream().map(GenerationOperation::getId).toList();
    }
    @Transactional(readOnly=true)
    public boolean referenced(Long invitation,String token,String png,String pdf) {
        if (invitations.existsByPngPathOrPdfPath(png,pdf)) return true;
        if(assets.existsBySourceDirectory(java.nio.file.Path.of(png).getParent().toString()))return true;
        // A restored volume can have a different absolute root. The immutable attempt UUID
        // remains the same, so retain its provenance even when the old source path changed.
        try{if(assets.existsById(GenerationFiles.versionOf(java.nio.file.Path.of(png).getParent())))return true;}
        catch(IllegalArgumentException ignored){ /* Older staging names have no asset identity. */ }
        return operations.findByInvitationId(invitation).map(op->op.getState().equals("PROCESSING") && op.getToken().equals(token)).orElse(false);
    }
}
