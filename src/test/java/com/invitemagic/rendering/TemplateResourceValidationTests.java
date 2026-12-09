package com.invitemagic.rendering;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TemplateResourceValidationTests {
    @Test void onlyAllowlistedInstalledResourcesCanBeAvailable() {
        var renderer = new SvgTemplateRenderer();
        assertTrue(renderer.isTemplateAvailable("ROYAL_GOLD"));
        assertTrue(renderer.isTemplateAvailable("ROYAL_MAROON"));
        assertFalse(renderer.isTemplateAvailable("FLORAL_PASTEL"));
        assertTrue(renderer.isTemplateAvailable("BOTANICAL"));
        assertFalse(renderer.isTemplateAvailable("../../application.properties"));
        assertFalse(renderer.isTemplateAvailable(null));
    }

    @Test void restoredCardsRenderBoundedBilingualNamesAndVenue() throws Exception {
        var renderer = new SvgTemplateRenderer();
        var png = new PreviewPngRenderer(com.invitemagic.template.PreviewProperties.defaults());
        for (String code : java.util.List.of("BOTANICAL", "ROYAL_MAROON")) {
            for (CardLanguage language : CardLanguage.values()) {
                String svg = renderer.render(code, "Ananya Alexandrina Shreya Priyadarshini Srivastava",
                        "श्री अर्जुन प्रताप सिंह Rajvardhan Dev", language.format(java.time.LocalDate.of(2027, 2, 15)),
                        "The Winter Garden Pavilion and Courtyard, The Grand Palace, नई दिल्ली", language);
                assertFalse(svg.contains("{{"));
                assertFalse(svg.contains("<text"), "Bundled font outlines should be used for every slot");
                try (var input = new java.io.ByteArrayInputStream(png.render(svg))) {
                    var decoded = javax.imageio.ImageIO.read(input);
                    assertEquals(1080, decoded.getWidth());
                    assertEquals(1350, decoded.getHeight());
                }
            }
        }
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
