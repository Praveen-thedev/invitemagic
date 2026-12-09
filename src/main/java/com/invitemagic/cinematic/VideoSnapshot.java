package com.invitemagic.cinematic;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.invitemagic.personalization.Personalization.Design;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import static com.invitemagic.cinematic.CinematicTemplate.*;

record VideoSnapshot(int schemaVersion, String engineRevision, String templateCode, int templateVersion,
        String templateDigest, Map<String,String> fontDigests, String locale, String profile,
        String musicCode, String musicDigest, int estimatedDurationMs, List<Scene> scenes, List<String> warnings,
        @JsonInclude(JsonInclude.Include.NON_NULL) Design personalization) {
    static final int SCHEMA = 1;
    static final int PERSONALIZED_SCHEMA = 2;
    static final String ENGINE = "palace-batik-ffmpeg-v1";
    static final String PROFILE = "h264-1080x1920-30-bt709-v1";

    VideoSnapshot {
        fontDigests = Collections.unmodifiableMap(new TreeMap<>(fontDigests));
        scenes = List.copyOf(scenes);
        warnings = List.copyOf(warnings);
    }

    VideoSnapshot(int schemaVersion,String engineRevision,String templateCode,int templateVersion,String templateDigest,
            Map<String,String> fontDigests,String locale,String profile,String musicCode,String musicDigest,
            int estimatedDurationMs,List<Scene> scenes,List<String> warnings) {
        this(schemaVersion,engineRevision,templateCode,templateVersion,templateDigest,fontDigests,locale,profile,
                musicCode,musicDigest,estimatedDurationMs,scenes,warnings,null);
    }

    record Scene(String key, SceneKind kind, String asset, String assetDigest, int durationMs, int overlapMs,
            Motion motion, Map<Slot,String> text) {
        Scene { text = Collections.unmodifiableMap(new TreeMap<>(text)); }
    }
}
