package com.invitemagic.template;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TemplateCatalogValidatorTests {
    @Test void strictDeploymentCheckRejectsActiveUnavailableTemplates() {
        var templates = mock(TemplateService.class);
        when(templates.unavailableActiveTemplates()).thenReturn(Map.of("BROKEN_CARD", List.of("missing SVG")));
        var failure = assertThrows(IllegalStateException.class,
                () -> new TemplateCatalogValidator(templates, true).run(new DefaultApplicationArguments()));
        assertTrue(failure.getMessage().contains("BROKEN_CARD=[missing SVG]"));
    }

    @Test void warningModeDoesNotPreventExistingApplicationStartup() {
        var templates = mock(TemplateService.class);
        when(templates.unavailableActiveTemplates()).thenReturn(Map.of("BROKEN_CARD", List.of("missing SVG")));
        when(templates.missingTemplateCodes()).thenReturn(List.of("BOTANICAL"));
        assertDoesNotThrow(() -> new TemplateCatalogValidator(templates, false).run(new DefaultApplicationArguments()));
        verify(templates).unavailableActiveTemplates();
        verify(templates).missingTemplateCodes();
        verifyNoMoreInteractions(templates);
    }

    @Test void strictDeploymentCheckAcceptsValidCatalog() {
        var templates = mock(TemplateService.class);
        when(templates.unavailableActiveTemplates()).thenReturn(Map.of());
        when(templates.missingTemplateCodes()).thenReturn(List.of());
        assertDoesNotThrow(() -> new TemplateCatalogValidator(templates, true).run(new DefaultApplicationArguments()));
    }
}
