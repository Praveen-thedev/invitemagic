package com.invitemagic.personalization;

import com.invitemagic.validation.PlainText;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

public final class Personalization {
    public static final int VERSION = 1;
    public record Crop(Integer x, Integer y, Integer zoom) {
        public void validate() {
            if (x == null || y == null || zoom == null || x < 0 || x > 1000 || y < 0 || y > 1000 || zoom < 1000 || zoom > 3000)
                throw invalid();
        }
    }
    public record Settings(Integer version, String palette, String font, String monogram, String initials,
            String firstFamily, String secondFamily, UUID photo, Crop crop) {}
    public record PhotoPin(UUID id, String digest) {}
    public record Design(int version, String catalogDigest, String card, Settings settings, PhotoPin photo) {}
    public record Art(Design design, BufferedImage photo) {}
    private record Palette(String id, List<String> swatches, Map<String,String> colors) {}
    private record Entry(String card, String video, int videoVersion, boolean photo, List<String> fonts,
            String ink, String accent, List<Palette> palettes) {}
    public record Swatch(String id, List<String> swatches) {}
    public record Capability(int version, String card, String video, int videoVersion, boolean photo,
            String aspect, List<String> fonts, List<Swatch> palettes) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final byte[] CATALOG = catalog();
    private static final String DIGEST = digest(CATALOG);
    private static final List<Entry> ENTRIES = List.of(JSON.readValue(CATALOG, Entry[].class));

    private Personalization() {}

    public static List<Capability> catalogCapabilities() {
        return ENTRIES.stream().map(entry -> new Capability(VERSION, entry.card(), entry.video(), entry.videoVersion(),
                entry.photo(), entry.photo() ? "1:1" : null, entry.fonts(),
                entry.palettes().stream().map(palette->new Swatch(palette.id(),palette.swatches())).toList())).toList();
    }

    public static Settings normalize(Settings settings, String card, String video, Integer version, boolean combined) {
        if (settings == null) return null;
        Entry entry = entry(card);
        if (!Objects.equals(settings.version(), VERSION) || (combined && (!entry.video().equals(video) || !Objects.equals(entry.videoVersion(), version)))) throw invalid();
        if (entry.palettes().stream().noneMatch(palette->palette.id().equals(settings.palette())) || settings.font()==null || !entry.fonts().contains(settings.font())
                || settings.monogram()==null || !Set.of("DEFAULT","HIDE","AUTO","CUSTOM").contains(settings.monogram())) throw invalid();
        String initials = clean(settings.initials(), 16);
        if ("CUSTOM".equals(settings.monogram())) {
            if (initials != null && (!initials.matches("[\\p{L}\\p{M}\\p{N} .·&-]+") || !initials.codePoints().anyMatch(Character::isLetterOrDigit)
                    || com.invitemagic.rendering.CinematicText.prepare(initials).hasReplacement())) throw invalid();
        } else if (initials != null) throw invalid();
        if ((settings.photo() == null) != (settings.crop() == null) || (settings.photo()!=null && !entry.photo())) throw invalid();
        if (settings.crop()!=null) settings.crop().validate();
        return new Settings(VERSION,settings.palette(),settings.font(),settings.monogram(),initials,
                clean(settings.firstFamily(),80),clean(settings.secondFamily(),80),settings.photo(),settings.crop());
    }

    public static Design resolve(String card, Settings settings, PhotoPin pin) {
        if(settings!=null && settings.monogram().equals("CUSTOM") && settings.initials()==null) throw invalid();
        if (settings == null || (settings.photo() == null && settings.firstFamily() == null && settings.secondFamily() == null
                && settings.palette().equals("ORIGINAL") && settings.font().equals("LORA") && settings.monogram().equals("DEFAULT"))) return null;
        return new Design(VERSION,DIGEST,card,settings,pin);
    }

    public static void validatePinned(Design design, String video, Integer version) {
        if (design == null) return;
        if (design.version()!=VERSION || !DIGEST.equals(design.catalogDigest())) throw invalid();
        var settings=normalize(design.settings(),design.card(),video,version,video!=null);
        if (settings == null || !settings.equals(design.settings()) || !Objects.equals(settings.photo(),design.photo()==null?null:design.photo().id())
                || (settings.monogram().equals("CUSTOM") && settings.initials()==null)
                || (design.photo()!=null && (design.photo().digest()==null || !design.photo().digest().matches("[a-f0-9]{64}")))) throw invalid();
    }

    public static String json(Design design) { return JSON.writeValueAsString(design); }
    public static Design fromJson(String data) { return JSON.readValue(data,Design.class); }
    public static String fingerprint(Design design) { return design==null?"":digest(json(design).getBytes(StandardCharsets.UTF_8)); }

    public static Map<String,String> colors(Design design) {
        return entry(design.card()).palettes().stream().filter(palette->palette.id().equals(design.settings().palette()))
                .findFirst().orElseThrow(Personalization::invalid).colors();
    }
    public static String ink(Design design) { String ink=entry(design.card()).ink();return colors(design).getOrDefault(ink,ink); }
    public static String accent(Design design) { String accent=entry(design.card()).accent();return colors(design).getOrDefault(accent,accent); }
    public static boolean italic(Design design) { return design!=null && "LORA_ITALIC".equals(design.settings().font()); }

    private static Entry entry(String card) {
        return ENTRIES.stream().filter(item->item.card().equals(card)).findFirst().orElseThrow(Personalization::invalid);
    }

    private static String clean(String value, int max) {
        if (value==null) return null;
        String text=PlainText.trim(PlainText.normalize(value));
        if (PlainText.hasUnsupportedControl(text) || text.indexOf('\n')>=0 || text.indexOf('\r')>=0 || text.codePointCount(0,text.length())>max
                || (max==80 && com.invitemagic.rendering.CinematicText.prepare(text).hasReplacement())) throw invalid();
        return text.isEmpty()?null:text;
    }

    private static byte[] catalog() {
        try (var in = new ClassPathResource("personalization/designs-v1.json").getInputStream()) { return in.readAllBytes(); }
        catch (java.io.IOException e) { throw new IllegalStateException("Personalization capability catalog is unavailable"); }
    }

    public static String digest(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Personalization is invalid or unsupported for this design");
    }
}
