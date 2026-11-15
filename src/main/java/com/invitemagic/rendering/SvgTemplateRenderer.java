package com.invitemagic.rendering;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import org.apache.batik.transcoder.TranscoderInput;
import org.apache.batik.transcoder.TranscoderOutput;
import org.apache.batik.transcoder.image.PNGTranscoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class SvgTemplateRenderer {

    // Classpath assets are immutable for the lifetime of this application instance.
    private final ConcurrentMap<String, Boolean> validatedResources = new ConcurrentHashMap<>();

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
        if (templateCode == null || !TEMPLATE_RESOURCES.containsKey(templateCode)) return false;
        return validatedResources.computeIfAbsent(templateCode, this::validateResource);
    }

    private boolean validateResource(String templateCode) {
        String path = TEMPLATE_RESOURCES.get(templateCode);
        if (!new ClassPathResource(path).exists()) return false;
        // Exercise the same substitution/escaping and Batik pipeline as previews.
        // No caller-supplied path is ever resolved, and the cache is bounded by the allowlist.
        try (var input = new ByteArrayInputStream(renderPreview(templateCode).getBytes(StandardCharsets.UTF_8));
             var output = new ByteArrayOutputStream()) {
            new PNGTranscoder().transcode(new TranscoderInput(input), new TranscoderOutput(output));
            return output.size() > 0;
        } catch (Exception e) {
            return false;
        }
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
