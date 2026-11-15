package com.invitemagic.rendering;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class SvgTemplateRenderer {

    private static final Pattern PLACEHOLDER =
            Pattern.compile("\\{\\{([A-Z_]+)}}");

    public String render(
            String templateCode,
            String bride,
            String groom,
            String date,
            String venue) {

        String svg = loadTemplate(templateCode);

        Map<String, String> values = Map.of(
                "BRIDE_NAME", XmlTextEscaper.escape(bride),
                "GROOM_NAME", XmlTextEscaper.escape(groom),
                "WEDDING_DATE", XmlTextEscaper.escape(date),
                "VENUE", XmlTextEscaper.escape(venue)
        );

        Matcher matcher = PLACEHOLDER.matcher(svg);

        StringBuffer result = new StringBuffer();

        while (matcher.find()) {

            String key = matcher.group(1);

            String replacement = values.get(key);

            if (replacement == null) {
                throw new IllegalArgumentException(
                        "Unknown SVG placeholder: " + key
                );
            }

            matcher.appendReplacement(
                    result,
                    Matcher.quoteReplacement(replacement)
            );
        }

        matcher.appendTail(result);

        if (PLACEHOLDER.matcher(result).find()) {
            throw new IllegalStateException(
                    "Unresolved SVG placeholders"
            );
        }

        return result.toString();
    }

    private static final Map<String, String> TEMPLATE_RESOURCES =
            Map.of(
                    "ROYAL_GOLD",
                    "templates/wedding/royal-gold.svg",

                    "ROYAL_MAROON",
                    "templates/wedding/royal-maroon.svg",

                    "FLORAL_PASTEL",
                    "templates/wedding/floral-pastel.svg"
            );

    public boolean isTemplateAvailable(String templateCode) {
        String path = TEMPLATE_RESOURCES.get(templateCode);
        return path != null && new ClassPathResource(path).exists();
    }

    private String loadTemplate(String templateCode) {

        String resourcePath = TEMPLATE_RESOURCES.get(templateCode);

        if (resourcePath == null) {
            throw new IllegalArgumentException(
                    "Unsupported template: " + templateCode
            );
        }

        try {
            ClassPathResource resource =
                    new ClassPathResource(resourcePath);

            try (var input = resource.getInputStream()) {
                return new String(
                        input.readAllBytes(),
                        StandardCharsets.UTF_8
                );
            }

        } catch (IOException e) {
            throw new IllegalStateException(
                    "Unable to load template: " + templateCode,
                    e
            );
        }
    }
    public String renderPreview(String templateCode) {

        Map<String, String> sampleData = Map.of(
                "BRIDE_NAME", "Ananya",
                "GROOM_NAME", "Arjun",
                "WEDDING_DATE", "15 February 2027",
                "VENUE", "The Grand Palace, New Delhi"
        );

        return render(templateCode, sampleData.get("BRIDE_NAME"),sampleData.get("GROOM_NAME"),
                sampleData.get("WEDDING_DATE"),
                sampleData.get("VENUE"));
    }
}
