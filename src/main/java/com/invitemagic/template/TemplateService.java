package com.invitemagic.template;

import com.invitemagic.template.dto.TemplateResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class TemplateService {

    private final InvitationTemplateRepository templateRepository;

    public TemplateService(
            InvitationTemplateRepository templateRepository) {
        this.templateRepository = templateRepository;
    }

    @Transactional(readOnly = true)
    public List<TemplateResponse> getActiveTemplates() {

        return templateRepository
                .findByActiveTrueOrderByTemplateNameAsc()
                .stream()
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
}