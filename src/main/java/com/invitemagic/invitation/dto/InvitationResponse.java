package com.invitemagic.invitation.dto;

public record InvitationResponse(
        Long invitationId,
        String status,
        String pngUrl,
        String pdfUrl
) {}
