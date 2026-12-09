package com.invitemagic.template;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

/** Database work only: resource validation/transcoding belongs outside these methods. */
@Service
public class TemplateCatalogReader {
    private final InvitationTemplateRepository repository;
    public TemplateCatalogReader(InvitationTemplateRepository repository) { this.repository = repository; }

    @Transactional(readOnly = true)
    public List<InvitationTemplate> activeTemplates() {
        return repository.findByActiveTrueOrderByTemplateNameAsc();
    }

    @Transactional(readOnly = true)
    public List<String> templateCodes() {
        return repository.findTemplateCodes();
    }

    @Transactional(readOnly = true)
    public InvitationTemplate activeTemplate(String code) {
        return repository.findByTemplateCodeAndActiveTrue(code).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or inactive template"));
    }
}
