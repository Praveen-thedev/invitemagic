package com.invitemagic.template;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TemplateCatalogValidatorTests {
    @Test void strictDeploymentCheckRejectsActiveUnavailableTemplates() {
        var templates = mock(TemplateService.class);
        when(templates.unavailableActiveTemplateCodes()).thenReturn(List.of("ROYAL_MAROON"));
        var failure = assertThrows(IllegalStateException.class,
                () -> new TemplateCatalogValidator(templates, true).run(new DefaultApplicationArguments()));
        assertTrue(failure.getMessage().contains("ROYAL_MAROON"));
    }

    @Test void warningModeDoesNotPreventExistingApplicationStartup() {
        var templates = mock(TemplateService.class);
        when(templates.unavailableActiveTemplateCodes()).thenReturn(List.of("BOTANICAL"));
        assertDoesNotThrow(() -> new TemplateCatalogValidator(templates, false).run(new DefaultApplicationArguments()));
        verify(templates).unavailableActiveTemplateCodes();
        verifyNoMoreInteractions(templates);
    }

    @Test void strictDeploymentCheckAcceptsValidCatalog() {
        var templates = mock(TemplateService.class);
        when(templates.unavailableActiveTemplateCodes()).thenReturn(List.of());
        assertDoesNotThrow(() -> new TemplateCatalogValidator(templates, true).run(new DefaultApplicationArguments()));
    }
}
