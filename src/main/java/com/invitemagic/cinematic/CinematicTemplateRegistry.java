package com.invitemagic.cinematic;

import com.invitemagic.event.ceremony.CeremonyType;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.LogicalType;
import static com.invitemagic.cinematic.CinematicTemplate.*;
import static com.invitemagic.cinematic.TrustedCinematicSvg.check;

@Component
final class CinematicTemplateRegistry {
    private static final int MAX_MANIFEST_BYTES = 64 * 1024;
    private static final int MAX_SVG_BYTES = 192 * 1024;
    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{2,39}");
    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9-]{0,31}");
    private static final Pattern ASSET_PATH = Pattern.compile("scenes/[a-z][a-z0-9-]{0,31}\\.svg");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .withCoercionConfig(LogicalType.Enum, config -> config.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail))
            .build();
    private final Map<Version, Registered> templates;

    CinematicTemplateRegistry() {
        this(findManifests());
    }

    CinematicTemplateRegistry(Resource[] manifests) {
        check(manifests.length > 0 && manifests.length <= 32, "invalid cinematic manifest inventory");
        var byVersion = new HashMap<Version, Registered>();
        for (int index = 0; index < manifests.length; index++) {
            var manifest = manifests[index];
            try {
                Registered registered = load(manifest);
                var template = registered.template();
                var key = new Version(template.templateCode(), template.templateVersion());
                check(byVersion.putIfAbsent(key, registered) == null, "duplicate cinematic template version");
            } catch (IllegalArgumentException e) {
                // Only emit validator-owned messages, never parser excerpts or resource paths.
                throw new IllegalStateException("Cinematic manifest " + (index + 1) + ": " + e.getMessage());
            } catch (Exception e) {
                throw new IllegalStateException("Cinematic manifest " + (index + 1) + ": invalid JSON or missing resource");
            }
        }
        templates = Map.copyOf(byVersion);
    }

    private static Resource[] findManifests() {
        try {
            return new PathMatchingResourcePatternResolver().getResources("classpath*:cinematic/*/v*/template.json");
        } catch (IOException e) {
            throw new IllegalStateException("Cinematic manifest inventory cannot be loaded");
        }
    }

    Registered find(String code, Integer version) {
        if (code == null || version == null || version <= 0 || !CODE.matcher(code).matches()) {
            throw invalidTemplate();
        }
        Registered match = templates.get(new Version(code, version));
        if (match == null) throw invalidTemplate();
        return match;
    }

    List<StoryboardDtos.TemplateSummary> catalog() {
        return templates.values().stream().map(Registered::template)
                .sorted(Comparator.comparing((CinematicTemplate t)->!t.templateCode().equals("ROYAL_PALACE_01"))
                        .thenComparing(CinematicTemplate::templateCode).thenComparingInt(CinematicTemplate::templateVersion))
                .map(t -> new StoryboardDtos.TemplateSummary(t.templateCode(), t.templateVersion(), t.displayNames(),
                        t.canvas(), List.of("en","hi"), true, true, true)).toList();
    }

    private static Registered load(Resource manifest) throws IOException {
        byte[] source = read(manifest, MAX_MANIFEST_BYTES);
        CinematicTemplate template;
        try {
            template = JSON.readValue(source, CinematicTemplate.class);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("manifest JSON does not match schema v1");
        }
        validate(template);
        var digest = sha256();
        digest.update(source);
        digest.update(read(new ClassPathResource("fonts/NotoSansDevanagari-Regular.ttf"), 2 * 1024 * 1024));
        digest.update(read(new ClassPathResource("fonts/Lora-Variable.ttf"), 2 * 1024 * 1024));
        var assets = new HashMap<String, byte[]>();
        for (String id : template.assets().keySet().stream().sorted().toList()) {
            var definition = template.assets().get(id);
            Resource resource = manifest.createRelative(definition.path());
            if (manifest.isFile() && resource.isFile()) {
                var parent = manifest.getFile().toPath().toAbsolutePath().normalize().getParent();
                var path = resource.getFile().toPath().toAbsolutePath().normalize();
                check(path.startsWith(parent) && path.toRealPath().equals(parent.toRealPath().resolve(parent.relativize(path))),
                        "artwork must stay under the template directory");
            }
            byte[] artwork = read(resource, MAX_SVG_BYTES);
            try {
                TrustedCinematicSvg.validate(artwork);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("asset " + id + " has " + e.getMessage());
            }
            digest.update(sha256().digest(artwork));
            assets.put(id, artwork);
        }
        return new Registered(template, assets, HexFormat.of().formatHex(digest.digest()));
    }

    static void validate(CinematicTemplate template) {
        check(template != null && template.templateCode() != null && CODE.matcher(template.templateCode()).matches()
                && template.templateVersion() > 0 && template.schemaVersion() == 1, "invalid code or schema version");
        check(template.displayNames().keySet().equals(Set.of("en","hi")) && template.displayNames().values().stream()
                .allMatch(value -> !value.isBlank() && value.length() <= 100), "invalid localized display names");
        check(new Canvas(576,1024).equals(template.canvas()), "invalid portrait canvas");
        check(!template.assets().isEmpty() && template.assets().size() <= 32, "invalid asset inventory");
        template.assets().forEach((id, asset) -> check(KEY.matcher(id).matches() && "image/svg+xml".equals(asset.mediaType())
                && asset.path() != null && ASSET_PATH.matcher(asset.path()).matches(), "invalid asset reference"));
        check(template.ceremonyLayouts().containsKey(CeremonyType.CUSTOM)
                && template.assets().keySet().containsAll(template.ceremonyLayouts().values()), "invalid ceremony layout mapping");
        check(template.scenes().size() == SceneKind.values().length, "invalid scene inventory");
        var keys = new HashSet<String>();
        var definitions = new EnumMap<SceneKind, SceneDefinition>(SceneKind.class);
        for (var scene : template.scenes()) {
            check(scene.kind() != null && scene.key() != null && KEY.matcher(scene.key()).matches() && keys.add(scene.key())
                    && definitions.putIfAbsent(scene.kind(), scene) == null, "invalid or duplicate scene key or kind");
            check(template.assets().containsKey(scene.layoutAssetId()), "unknown scene layout asset");
            check(scene.durationMs() >= 1000 && scene.durationMs() <= 15000, "invalid scene duration");
            validateSlots(scene);
            var transition = scene.transitionOut();
            check(transition != null && transition.type() != null
                    && (transition.type() == TransitionType.CUT ? transition.durationMs() == 0
                    : transition.durationMs() > 0 && transition.durationMs() <= 750),
                    "invalid scene transition");
        }
        check(definitions.get(SceneKind.CLOSING).transitionOut().type() == TransitionType.CUT, "closing transition must cut");
        for (SceneKind from : SceneKind.values()) {
            var current = definitions.get(from);
            for (SceneKind to : successors(from)) {
                check(current.transitionOut().durationMs() < Math.min(current.durationMs(),definitions.get(to).durationMs()),
                        "transition exceeds adjacent duration");
            }
        }
    }

    private static List<SceneKind> successors(SceneKind kind) {
        return switch (kind) {
            case OPENING -> List.of(SceneKind.COUPLE_REVEAL);
            case COUPLE_REVEAL -> List.of(SceneKind.CEREMONY,SceneKind.PRIMARY_WEDDING);
            case CEREMONY -> List.of(SceneKind.CEREMONY,SceneKind.PRIMARY_WEDDING,SceneKind.CLOSING);
            case PRIMARY_WEDDING -> List.of(SceneKind.CLOSING);
            case CLOSING -> List.of();
        };
    }

    private static void validateSlots(SceneDefinition scene) {
        var slots = EnumSet.noneOf(Slot.class);
        int bottom = 0;
        for (var box : scene.textSlots()) {
            check(box.slot() != null && slots.add(box.slot()) && box.y() >= bottom && box.y() <= 1860
                    && box.width() >= 200 && box.width() <= 940 && box.height() >= 32 && box.height() <= 320
                    && box.y() + box.height() <= 1860 && box.lines() >= 1 && box.lines() <= 5
                    && box.minFontSize() >= 25 && box.fontSize() >= box.minFontSize() && box.fontSize() <= 120
                    && box.fill() != null && box.fill().matches("#[0-9A-Fa-f]{6}"), "invalid or overlapping text slot");
            bottom = box.y() + box.height();
        }
        Set<Slot> required = switch (scene.kind()) {
            case OPENING -> Set.of(Slot.TITLE, Slot.MONOGRAM);
            case COUPLE_REVEAL -> Set.of(Slot.BRIDE, Slot.GROOM);
            case CEREMONY, PRIMARY_WEDDING -> Set.of(Slot.TITLE, Slot.DATE, Slot.VENUE);
            case CLOSING -> Set.of(Slot.CLOSING);
        };
        check(slots.containsAll(required), "missing required text slot");
    }

    private static byte[] read(Resource resource, int maximum) throws IOException {
        try (var input = resource.getInputStream()) {
            byte[] bytes = input.readNBytes(maximum + 1);
            check(bytes.length > 0 && bytes.length <= maximum, "invalid resource size");
            return bytes;
        }
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    private static ResponseStatusException invalidTemplate() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown cinematic template version");
    }

    private record Version(String code, int version) {}
    record Registered(CinematicTemplate template, Map<String, byte[]> assets, String digest) {
        Registered {
            var copy = new HashMap<String, byte[]>();
            assets.forEach((id, artwork) -> copy.put(id, artwork.clone()));
            assets = Map.copyOf(copy);
        }

        byte[] artwork(String id) { return assets.get(id).clone(); }

        @Override public Map<String, byte[]> assets() {
            var copy = new HashMap<String, byte[]>();
            assets.forEach((id, artwork) -> copy.put(id, Arrays.copyOf(artwork, artwork.length)));
            return Map.copyOf(copy);
        }
    }
}
