package com.invitemagic.rendering;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import com.invitemagic.template.PreviewProperties;
import com.invitemagic.cinematic.PremiumFamilies;
import com.invitemagic.personalization.Artwork;
import com.invitemagic.personalization.Personalization.Design;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.Set;
import java.time.LocalDate;
import java.util.function.Function;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class SvgTemplateRenderer {

    // Classpath assets are immutable for the lifetime of this application instance.
    private final ConcurrentMap<String, Optional<String>> validatedResources = new ConcurrentHashMap<>();
    private final PreviewPngRenderer previewRenderer;

    public SvgTemplateRenderer() { this(new PreviewPngRenderer(PreviewProperties.defaults())); }

    @Autowired
    public SvgTemplateRenderer(PreviewPngRenderer previewRenderer) { this.previewRenderer = previewRenderer; }

    private static final Pattern PLACEHOLDER =
            Pattern.compile("\\{\\{([A-Z_]+)}}");

    private static final Pattern TEXT_TOKEN = Pattern.compile(
            "<text\\b([^>]+)>\\s*\\{\\{([A-Z_]+)}}\\s*</text>");
    private static final Pattern DEVANAGARI = Pattern.compile("\\p{IsDevanagari}");
    private static final Set<String> BOUNDED_STATIC_CARDS = Set.of("BOTANICAL", "ROYAL_MAROON");
    private static final Set<String> REQUIRED_SLOTS = Set.of("BRIDE_NAME", "GROOM_NAME", "WEDDING_DATE", "VENUE");

    public String render(String templateCode, String bride, String groom, String date, String venue) {
        return render(templateCode, bride, groom, date, venue, CardLanguage.EN);
    }

    public String render(String templateCode, String bride, String groom, String date, String venue,
            CardLanguage language) {
        return render(templateCode,bride,groom,date,venue,language,null);
    }

    public String render(String templateCode, String bride, String groom, String date, String venue,
            CardLanguage language,Design design) {
        if(design!=null && !templateCode.equals(design.card())) throw com.invitemagic.personalization.Personalization.invalid();
        String svg = Artwork.recolor(loadTemplate(templateCode),design);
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
            if (BOUNDED_STATIC_CARDS.contains(templateCode) || PremiumFamilies.forCard(templateCode) != null)
                return boundedOutline(match.group(1),name,value,language,design);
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
        if(design!=null) {
            try {
                String monogram=Artwork.cardMonogram(design,bride,groom,language.locale());
                String extras=svgPaths(Artwork.outlines(monogram,language.locale(),new Artwork.Box(166,580,64,45,25,1),
                        com.invitemagic.personalization.Personalization.ink(design),design))
                        +svgPaths(Artwork.families(design,language.locale(),false,design.photo()!=null));
                rendered=rendered.replace("</svg>",extras+"</svg>");
            } catch(CinematicText.Overflow e) { throw overflow(); }
        }
        return rendered;
    }

    private static String boundedOutline(String attributes,String slot,String value,CardLanguage language,Design design) {
        try {
            Artwork.Box box=design!=null && design.photo()!=null?Artwork.photoCardBox(slot):new Artwork.Box(
                    Integer.parseInt(attribute(attributes,"data-top")),Integer.parseInt(attribute(attributes,"data-width")),
                    Integer.parseInt(attribute(attributes,"data-height")),Integer.parseInt(attribute(attributes,"font-size")),
                    Integer.parseInt(attribute(attributes,"data-min")),Integer.parseInt(attribute(attributes,"data-lines")));
            if(box==null) return "";
            String fill=attribute(attributes,"fill");
            var paths=Artwork.outlines(value,language.locale(),box,fill,design);
            if(design!=null) return svgPaths(paths);
            var original=new StringBuilder("<g fill=\"").append(fill).append("\">");
            for(var path:paths) original.append("<path d=\"").append(path.path()).append("\"/>");
            return original.append("</g>").toString();
        } catch(CinematicText.Overflow e) { throw overflow(); }
    }

    private static String svgPaths(java.util.List<Artwork.TextPath> paths) {
        var outline=new StringBuilder();
        for(var path:paths) outline.append("<path fill=\"").append(path.fill()).append("\" d=\"").append(path.path()).append("\"/>");
        return outline.toString();
    }

    private static ResponseStatusException overflow() {
        return new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Card text is too long for this design");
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

                    "BOTANICAL",
                    "templates/wedding/botanical.svg",

                    "FLORAL_PASTEL",
                    "templates/wedding/floral-pastel.svg"
            );

    public boolean isTemplateAvailable(String templateCode) {
        return resourceProblem(templateCode).isEmpty();
    }

    public static Set<String> legacyCatalogCodes() {
        return Set.of("BOTANICAL", "ROYAL_GOLD", "ROYAL_MAROON");
    }

    public Optional<String> resourceProblem(String templateCode) {
        if (templateCode == null || resource(templateCode) == null) return Optional.of("no allowlisted SVG resource");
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

    private Optional<String> validateResource(String templateCode) {
        String path = resource(templateCode);
        if (!new ClassPathResource(path).exists()) return Optional.of("missing SVG " + path);
        // Exercise the same substitution/escaping and Batik pipeline as previews.
        // No caller-supplied path is ever resolved, and the cache is bounded by the allowlist.
        try {
            var slots = TEXT_TOKEN.matcher(loadTemplate(templateCode)).results()
                    .map(match -> match.group(2)).collect(java.util.stream.Collectors.toSet());
            if (!slots.containsAll(REQUIRED_SLOTS)) return Optional.of("missing wedding text slots in " + path);
            for (CardLanguage language : CardLanguage.values()) {
                if (previewRenderer.render(renderPreview(templateCode, language)).length == 0)
                    return Optional.of("empty preview from " + path + " (" + language.code() + ")");
            }
            return Optional.empty();
        } catch (ResponseStatusException e) {
            // Saturation is transient; never memoize it as an unavailable design.
            if (e.getStatusCode().value() == 503) throw e;
            return Optional.of("invalid SVG or preview layout in " + path);
        } catch (Exception e) {
            return Optional.of("invalid SVG or preview layout in " + path);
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
