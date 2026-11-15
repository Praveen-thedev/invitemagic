package com.invitemagic.rendering;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TemplateResourceValidationTests {
    @Test void onlyAllowlistedInstalledResourcesCanBeAvailable() {
        var renderer = new SvgTemplateRenderer();
        assertTrue(renderer.isTemplateAvailable("ROYAL_GOLD"));
        assertFalse(renderer.isTemplateAvailable("ROYAL_MAROON"));
        assertFalse(renderer.isTemplateAvailable("FLORAL_PASTEL"));
        assertFalse(renderer.isTemplateAvailable("BOTANICAL"));
        assertFalse(renderer.isTemplateAvailable("../../application.properties"));
        assertFalse(renderer.isTemplateAvailable(null));
    }

    @Test void placeholderFailuresAndMalformedSvgAreUnavailable() {
        var invalidPlaceholder = new SvgTemplateRenderer() {
            @Override public String renderPreview(String code) {
                throw new IllegalArgumentException("Unknown SVG placeholder");
            }
        };
        var malformed = new SvgTemplateRenderer() {
            @Override public String renderPreview(String code) { return "<svg"; }
        };
        assertFalse(invalidPlaceholder.isTemplateAvailable("ROYAL_GOLD"));
        assertFalse(malformed.isTemplateAvailable("ROYAL_GOLD"));
        assertThrows(IllegalStateException.class,
                () -> new SvgTemplateRenderer().render("ROYAL_GOLD", "{{UNKNOWN}}", "Arjun", "Date", "Venue"));
    }
}
