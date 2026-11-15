package com.invitemagic.template;

import com.invitemagic.template.dto.TemplateResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import com.invitemagic.rendering.SvgTemplateRenderer;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TemplateService {

    private final InvitationTemplateRepository templateRepository;
    private final SvgTemplateRenderer renderer;

    public TemplateService(
            InvitationTemplateRepository templateRepository, SvgTemplateRenderer renderer) {
        this.templateRepository = templateRepository;
        this.renderer = renderer;
    }

    @Transactional(readOnly = true)
    public List<TemplateResponse> getActiveTemplates() {

        return templateRepository
                .findByActiveTrueOrderByTemplateNameAsc()
                .stream()
                .filter(template -> renderer.isTemplateAvailable(template.getTemplateCode()))
                .map(template -> new TemplateResponse(
                        template.getId(),
                        template.getTemplateCode(),
                        template.getTemplateName(),
                        template.getCategory(),
                        "/api/v1/templates/"
                                + template.getTemplateCode()
                                + "/preview"
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public InvitationTemplate requireAvailableActiveTemplate(String code) {
        InvitationTemplate template = templateRepository.findByTemplateCodeAndActiveTrue(code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Invalid or inactive template"));
        if (!renderer.isTemplateAvailable(template.getTemplateCode())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Template design is unavailable");
        }
        return template;
    }

    @Transactional(readOnly = true)
    public List<String> unavailableActiveTemplateCodes() {
        return templateRepository.findByActiveTrueOrderByTemplateNameAsc().stream()
                .map(InvitationTemplate::getTemplateCode)
                .filter(code -> !renderer.isTemplateAvailable(code))
                .toList();
    }
}
