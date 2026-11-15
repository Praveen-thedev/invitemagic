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
    public GenerationReconciliationReader(GenerationOperationRepository operations,InvitationRepository invitations) {
        this.operations=operations; this.invitations=invitations;
    }
    @Transactional(readOnly=true)
    public List<Long> stale(Instant now) {
        return operations.findByStateAndLeaseUntilBeforeOrderByIdAsc("PROCESSING",now,PageRequest.of(0,100)).stream().map(GenerationOperation::getId).toList();
    }
    @Transactional(readOnly=true)
    public boolean referenced(Long invitation,String token,String png,String pdf) {
        if (invitations.existsByPngPathOrPdfPath(png,pdf)) return true;
        return operations.findByInvitationId(invitation).map(op->op.getState().equals("PROCESSING") && op.getToken().equals(token)).orElse(false);
    }
}
