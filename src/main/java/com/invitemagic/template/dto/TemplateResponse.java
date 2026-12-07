package com.invitemagic.template.dto;

import com.invitemagic.cinematic.PremiumFamilies;

public record TemplateResponse(
        Long id,
        String templateCode,
        String templateName,
        String category,
        String previewUrl,
        PremiumFamilies.Family family
) {
}
