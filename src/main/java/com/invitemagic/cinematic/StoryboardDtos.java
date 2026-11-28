package com.invitemagic.cinematic;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import static com.invitemagic.cinematic.CinematicTemplate.*;

final class StoryboardDtos {
    private StoryboardDtos() {}

    record Options(@NotNull String templateCode, @NotNull @Positive Integer templateVersion, @NotNull String locale,
            @Size(max = 30) List<@NotNull @Positive Long> ceremonyIds, boolean includeHashtag,
            String messageLanguage, String hashtagOverride, String closingText) {}
    record PreviewRequest(@NotNull @Valid Options options, @NotNull String snapshotFingerprint) {}

    record TemplateSummary(String templateCode, int templateVersion, Map<String, String> displayNames,
            Canvas canvas, List<String> locales, boolean ceremonySelection, boolean hashtag, boolean customClosing) {}

    record SceneManifest(String sceneKey, SceneKind kind, String title, int startMs, int durationMs,
            TransitionDefinition transitionOut, Motion motion) {}

    record Storyboard(String templateCode, int templateVersion, String locale, String snapshotFingerprint,
            Canvas canvas, int totalDurationMs, List<SceneManifest> scenes, List<String> warnings) {
        Storyboard {
            scenes = List.copyOf(scenes);
            warnings = List.copyOf(warnings);
        }
    }
}
