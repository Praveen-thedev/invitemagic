package com.invitemagic.cinematic;

import com.invitemagic.personalization.Personalization;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Bundled identities for matching artwork. Active card eligibility stays in the database catalog. */
@Component
public final class PremiumFamilies {
    public record Family(String cardCode,String cinematicCode,int cinematicVersion,String category,
                         String art,Map<String,String> names,Map<String,String> description) {}

    private static final Map<String,Family> BY_CARD=load();
    private static final int MAX_THUMBNAIL_BYTES = 128 * 1024;
    private final Map<String, List<String>> problems;

    PremiumFamilies(CinematicTemplateRegistry registry) {
        var issues = new LinkedHashMap<String, List<String>>();
        for (var family : BY_CARD.values()) {
            var familyIssues = new ArrayList<String>();
            String variant = family.cinematicCode() + "/v" + family.cinematicVersion();
            try {
                if (!registry.find(family.cinematicCode(), family.cinematicVersion()).template()
                        .displayNames().equals(family.names())) {
                    familyIssues.add("cinematic display names differ for " + variant);
                }
            } catch (org.springframework.web.server.ResponseStatusException missing) {
                familyIssues.add("missing cinematic variant " + variant);
            }
            for (String language : family.names().keySet()) {
                String path = thumbnailResource(family, language);
                try {
                    thumbnail(family, language);
                } catch (IOException invalid) {
                    familyIssues.add("missing or invalid thumbnail " + path);
                }
            }
            if (!familyIssues.isEmpty()) issues.put(family.cardCode(), familyIssues);
        }
        var seen = new java.util.HashSet<String>();
        for (var capability : Personalization.catalogCapabilities()) {
            var family = forCard(capability.card());
            if (!seen.add(capability.card()) || family == null ||
                    !family.cinematicCode().equals(capability.video()) ||
                    family.cinematicVersion() != capability.videoVersion() ||
                    capability.fonts().isEmpty() ||
                    !Set.of("LORA", "LORA_ITALIC").containsAll(capability.fonts()) ||
                    capability.palettes().stream().noneMatch(palette -> "ORIGINAL".equals(palette.id()))) {
                issues.computeIfAbsent(capability.card(), ignored -> new ArrayList<>())
                        .add("invalid pairing or options in personalization/designs-v1.json");
            }
        }
        problems = issues.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
    }

    public static PremiumFamilies inspectBundled() {
        return new PremiumFamilies(new CinematicTemplateRegistry());
    }

    public static Set<String> cardCodes() { return BY_CARD.keySet(); }

    public Map<String, List<String>> problems() { return problems; }

    public List<Personalization.Capability> availableCapabilities() {
        return Personalization.catalogCapabilities().stream()
                .filter(capability -> !problems.containsKey(capability.card()))
                .toList();
    }

    public static Family forCard(String code) { return code==null?null:BY_CARD.get(code); }
    public static String cardResource(String code) {
        var family=forCard(code);
        return family==null?null:"templates/wedding/"+family.art()+".svg";
    }
    public static String thumbnailResource(Family family,String language) {
        return "templates/thumbnails/"+family.art()+"-"+language+".png";
    }

    public static byte[] thumbnail(Family family, String language) throws IOException {
        try (var input = new ClassPathResource(thumbnailResource(family, language)).getInputStream()) {
            byte[] bytes = input.readNBytes(MAX_THUMBNAIL_BYTES + 1);
            if (bytes.length < 8 || bytes.length > MAX_THUMBNAIL_BYTES)
                throw new IOException("Thumbnail size outside bounds");
            try (var imageInput = new MemoryCacheImageInputStream(new java.io.ByteArrayInputStream(bytes))) {
                var reader = ImageIO.getImageReadersByFormatName("png").next();
                try {
                    reader.setInput(imageInput, true, true);
                    int width = reader.getWidth(0);
                    int height = reader.getHeight(0);
                    if (width < 1 || height < 1 || width > 1080 || height > 1350)
                        throw new IOException("Thumbnail dimensions outside bounds");
                    reader.read(0);
                } finally {
                    reader.dispose();
                }
            }
            return bytes;
        }
    }

    private static Map<String,Family> load() {
        var mapper=JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        try(var input=new ClassPathResource("templates/premium-families.json").getInputStream()) {
            var entries=List.of(mapper.readValue(input,Family[].class));
            var cards=new LinkedHashMap<String,Family>();
            var cinema=new java.util.HashSet<String>();
            var artwork=new java.util.HashSet<String>();
            for(var entry:entries) {
                if(!entry.cardCode().matches("[A-Z][A-Z0-9_]{2,39}") ||
                        !entry.cinematicCode().matches("[A-Z][A-Z0-9_]{2,39}") || entry.cinematicVersion() < 1 ||
                        !entry.art().matches("[a-z][a-z-]{2,31}") ||
                        !entry.names().keySet().equals(java.util.Set.of("en","hi")) ||
                        !entry.description().keySet().equals(entry.names().keySet()) ||
                        cards.putIfAbsent(entry.cardCode(),entry)!=null || !cinema.add(entry.cinematicCode()) ||
                        !artwork.add(entry.art())) {
                    throw new IllegalStateException("Invalid premium family inventory");
                }
            }
            return Map.copyOf(cards);
        } catch(IOException e) { throw new IllegalStateException("Premium family inventory unavailable",e); }
    }
}
