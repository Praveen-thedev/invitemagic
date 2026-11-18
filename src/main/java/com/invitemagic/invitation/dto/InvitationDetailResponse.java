package com.invitemagic.invitation.dto;

import java.time.LocalDateTime;

public record InvitationDetailResponse(
        Long id,
        Long eventId,
        String templateCode,
        String templateName,
        String status,
        String imageUrl,
        String pdfUrl,
        LocalDateTime createdAt,
        String language
) {}
