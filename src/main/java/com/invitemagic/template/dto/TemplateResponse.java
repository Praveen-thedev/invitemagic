package com.invitemagic.template.dto;

public record TemplateResponse(
        Long id,
        String templateCode,
        String templateName,
        String category,
        String previewUrl
) {
}