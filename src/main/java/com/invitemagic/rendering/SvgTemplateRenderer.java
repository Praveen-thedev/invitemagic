package com.invitemagic.rendering;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import com.invitemagic.template.PreviewProperties;
import com.invitemagic.cinematic.PremiumFamilies;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.ResourceBundle;
import java.time.LocalDate;
import java.util.function.Function;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class SvgTemplateRenderer {

    // Classpath assets are immutable for the lifetime of this application instance.
    private final ConcurrentMap<String, Boolean> validatedResources = new ConcurrentHashMap<>();
    private final PreviewPngRenderer previewRenderer;

    public SvgTemplateRenderer() { this(new PreviewPngRenderer(PreviewProperties.defaults())); }

    @Autowired
    public SvgTemplateRenderer(PreviewPngRenderer previewRenderer) { this.previewRenderer = previewRenderer; }

    private static final Pattern PLACEHOLDER =
            Pattern.compile("\\{\\{([A-Z_]+)}}");

    private static final Pattern TEXT_TOKEN = Pattern.compile(
            "<text\\b([^>]+)>\\s*\\{\\{([A-Z_]+)}}\\s*</text>");
    private static final Pattern DEVANAGARI = Pattern.compile("\\p{IsDevanagari}");

    public String render(String templateCode, String bride, String groom, String date, String venue) {
        return render(templateCode, bride, groom, date, venue, CardLanguage.EN);
    }

    public String render(String templateCode, String bride, String groom, String date, String venue,
            CardLanguage language) {
        String svg = loadTemplate(templateCode);
        ResourceBundle wording = ResourceBundle.getBundle("messages", language.locale(),
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
        Map<String, String> values = Map.of(
                "BRIDE_NAME", bride == null ? "" : bride,
                "GROOM_NAME", groom == null ? "" : groom,
                "WEDDING_DATE", wording.getString("card.date").replace("{0}", date == null ? "" : date),
                "VENUE", wording.getString("card.venue").replace("{0}", venue == null ? "" : venue),
                "CARD_FAMILY", wording.getString("card.family"),
                "CARD_TITLE", wording.getString("card.title"),
                "CARD_AND", wording.getString("card.and"),
                "CARD_INVITE", wording.getString("card.invite"),
                "CARD_FOOTER", wording.getString("card.footer"));
        String rendered = replace(TEXT_TOKEN, svg, match -> {
            String name = match.group(2);
            String value = values.get(name);
            if (value == null) throw new IllegalArgumentException("Unknown SVG placeholder: " + name);
            if (PremiumFamilies.forCard(templateCode)!=null) return premiumOutline(match.group(1),value,language);
            if (language == CardLanguage.EN && !DEVANAGARI.matcher(value).find()) {
                return replace(PLACEHOLDER, match.group(), token -> XmlTextEscaper.escape(values.get(token.group(1))));
            }
            String attributes = match.group(1);
            int lines = name.equals("VENUE") ? 3 : name.endsWith("_NAME") ? 2 : 1;
            return ShapedCardText.outline(value, Double.parseDouble(attribute(attributes, "x")),
                    Double.parseDouble(attribute(attributes, "y")),
                    Float.parseFloat(attribute(attributes, "font-size")), attribute(attributes, "fill"), lines);
        });
        if (PLACEHOLDER.matcher(rendered).find()) throw new IllegalStateException("Unresolved SVG placeholders");
        return rendered;
    }

    private static String premiumOutline(String attributes,String value,CardLanguage language) {
        try {
            var prepared=CinematicText.prepare(value);
            var paths=CinematicText.paths(prepared.text(),language.locale(),
                    Integer.parseInt(attribute(attributes,"data-top")),Integer.parseInt(attribute(attributes,"data-width")),
                    Integer.parseInt(attribute(attributes,"data-height")),Integer.parseInt(attribute(attributes,"font-size")),
                    Integer.parseInt(attribute(attributes,"data-min")),Integer.parseInt(attribute(attributes,"data-lines")));
            var outline=new StringBuilder("<g fill=\"").append(attribute(attributes,"fill")).append("\">");
            for(var path:paths) outline.append("<path d=\"").append(path).append("\"/>");
            return outline.append("</g>").toString();
        } catch(CinematicText.Overflow e) {
            throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "Card text is too long for this design");
        }
    }

    private static String attribute(String attributes, String name) {
        var matcher = Pattern.compile("(?:^|\\s)" + name + "=\"([^\"]+)\"").matcher(attributes);
        if (!matcher.find()) throw new IllegalStateException("Missing template text attribute " + name);
        return matcher.group(1);
    }

    private static String replace(Pattern pattern, String value, Function<Matcher, String> replacement) {
        var matcher = pattern.matcher(value);
        var result = new StringBuilder();
        while (matcher.find()) matcher.appendReplacement(result, Matcher.quoteReplacement(replacement.apply(matcher)));
        return matcher.appendTail(result).toString();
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
        if (templateCode == null || resource(templateCode)==null) return false;
        return validatedResources.computeIfAbsent(templateCode, this::validateResource);
    }

    public String studioRevision(String code) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(loadTemplate(code).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("Template revision unavailable",e);
        }
    }

    private boolean validateResource(String templateCode) {
        String path = resource(templateCode);
        if (!new ClassPathResource(path).exists()) return false;
        // Exercise the same substitution/escaping and Batik pipeline as previews.
        // No caller-supplied path is ever resolved, and the cache is bounded by the allowlist.
        try {
            return previewRenderer.render(renderPreview(templateCode)).length > 0;
        } catch (ResponseStatusException e) {
            // Saturation is transient; never memoize it as an unavailable design.
            if (e.getStatusCode().value() == 503) throw e;
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private String loadTemplate(String templateCode) {

        String resourcePath = resource(templateCode);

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
    private static String resource(String code) {
        String premium=PremiumFamilies.cardResource(code);
        return premium==null?TEMPLATE_RESOURCES.get(code):premium;
    }
    public String renderPreview(String templateCode) {
        return render(templateCode, "Ananya", "Arjun", "15 February 2027", "The Grand Palace, New Delhi");
    }

    public String renderPreview(String templateCode, CardLanguage language) {
        if (language == CardLanguage.EN) return renderPreview(templateCode);
        return render(templateCode, "प्रिया", "श्री अर्जुन", language.format(LocalDate.of(2027, 2, 15)),
                "क्षेत्र सभागार, नई दिल्ली", language);
    }
}
