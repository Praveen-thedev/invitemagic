package com.invitemagic.template;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Read-only startup check; never activates, deactivates or rewrites database records. */
@Component
public class TemplateCatalogValidator implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(TemplateCatalogValidator.class);
    private final TemplateService templates;
    private final boolean failOnUnavailable;

    public TemplateCatalogValidator(TemplateService templates,
            @Value("${app.templates.fail-on-unavailable:false}") boolean failOnUnavailable) {
        this.templates = templates;
        this.failOnUnavailable = failOnUnavailable;
    }

    @Override
    public void run(ApplicationArguments args) {
        var unavailable = templates.unavailableActiveTemplates();
        if (!unavailable.isEmpty()) {
            if (failOnUnavailable) {
                throw new IllegalStateException("Active template designs are unavailable: " + unavailable);
            }
            log.warn("Active template designs are unavailable and excluded from the catalog: {}", unavailable);
        }
        var missing = templates.missingTemplateCodes();
        if (!missing.isEmpty()) {
            log.warn("Bundled template codes missing from the database: {}. See the template catalog seed runbook.", missing);
        }
    }
}
