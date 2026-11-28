package com.invitemagic.cinematic;

import com.invitemagic.event.ceremony.CeremonyType;
import java.util.List;
import java.util.Map;

record CinematicTemplate(String templateCode, int templateVersion, int schemaVersion,
        Map<String, String> displayNames, Canvas canvas, List<SceneDefinition> scenes,
        Map<String, AssetReference> assets, Map<CeremonyType, String> ceremonyLayouts) {
    CinematicTemplate {
        displayNames = Map.copyOf(displayNames);
        scenes = List.copyOf(scenes);
        assets = Map.copyOf(assets);
        ceremonyLayouts = Map.copyOf(ceremonyLayouts);
    }

    SceneDefinition scene(SceneKind kind) {
        return scenes.stream().filter(scene -> scene.kind() == kind).findFirst().orElseThrow();
    }

    record Canvas(int width, int height) {}
    record AssetReference(String path, String mediaType) {}
    enum SceneKind { OPENING, COUPLE_REVEAL, CEREMONY, PRIMARY_WEDDING, CLOSING }
    enum TransitionType { CUT, CROSSFADE }
    enum Motion { NONE, SLOW_ZOOM_IN, SLOW_PAN }
    enum Slot { KICKER, MONOGRAM, BRIDE, GROOM, CONNECTOR, TITLE, DATE, TIME, VENUE, CITY, CLOSING, HASHTAG }

    record TransitionDefinition(TransitionType type, int durationMs) {}
    record TextSlot(Slot slot, int y, int width, int height, int fontSize, int minFontSize, int lines, String fill) {}
    record SceneDefinition(String key, SceneKind kind, int durationMs, String layoutAssetId,
            List<TextSlot> textSlots, TransitionDefinition transitionOut, Motion motion) {
        SceneDefinition { textSlots = List.copyOf(textSlots); }
    }
}
