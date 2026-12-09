package com.invitemagic.template;

import com.invitemagic.template.dto.TemplateResponse;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TemplateService {

    private final TemplateCatalogReader reader;
    private final TemplateCatalogResources resources;

    public TemplateService(
            TemplateCatalogReader reader, TemplateCatalogResources resources) {
        this.reader = reader;
        this.resources = resources;
    }

    public List<TemplateResponse> getActiveTemplates() {

        return reader.activeTemplates()
                .stream()
                .filter(template -> resources.problems(template.getTemplateCode()).isEmpty())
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
        if (!resources.problems(template.getTemplateCode()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Template design is unavailable");
        }
        return template;
    }

    public Map<String, List<String>> unavailableActiveTemplates() {
        var unavailable = new TreeMap<String, List<String>>();
        for (var template : reader.activeTemplates()) {
            String code = template.getTemplateCode();
            var problems = resources.problems(code);
            if (!problems.isEmpty()) unavailable.put(code, problems);
        }
        return unavailable;
    }

    public List<String> missingTemplateCodes() {
        var missing = new TreeSet<>(TemplateCatalogResources.expectedCodes());
        missing.removeAll(reader.templateCodes());
        return List.copyOf(missing);
    }
}
