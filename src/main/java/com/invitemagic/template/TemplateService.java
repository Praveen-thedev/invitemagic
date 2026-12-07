package com.invitemagic.template;

import com.invitemagic.template.dto.TemplateResponse;
import org.springframework.stereotype.Service;

import java.util.List;
import com.invitemagic.rendering.SvgTemplateRenderer;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TemplateService {

    private final TemplateCatalogReader reader;
    private final SvgTemplateRenderer renderer;

    public TemplateService(
            TemplateCatalogReader reader, SvgTemplateRenderer renderer) {
        this.reader = reader;
        this.renderer = renderer;
    }

    public List<TemplateResponse> getActiveTemplates() {

        return reader.activeTemplates()
                .stream()
                .filter(template -> renderer.isTemplateAvailable(template.getTemplateCode()))
                .map(template -> new TemplateResponse(
                        template.getId(),
                        template.getTemplateCode(),
                        template.getTemplateName(),
                        template.getCategory(),
                        "/api/v1/templates/"
                                + template.getTemplateCode()
                                 + "/preview",
                        com.invitemagic.cinematic.PremiumFamilies.forCard(template.getTemplateCode())
                ))
                .toList();
    }

    public InvitationTemplate requireAvailableActiveTemplate(String code) {
        InvitationTemplate template = reader.activeTemplate(code);
        if (!renderer.isTemplateAvailable(template.getTemplateCode())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Template design is unavailable");
        }
        return template;
    }

    public List<String> unavailableActiveTemplateCodes() {
        return reader.activeTemplates().stream()
                .map(InvitationTemplate::getTemplateCode)
                .filter(code -> !renderer.isTemplateAvailable(code))
                .toList();
    }
}
