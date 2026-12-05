package com.invitemagic.cinematic;

import com.invitemagic.messaging.MessageText;
import com.invitemagic.validation.PlainText;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Component
final class VideoSnapshotCodec {
    private static final int MAX_PAYLOAD = 512 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    record Encoded(String payload, String digest) {}

    Encoded encode(VideoSnapshot snapshot) {
        byte[] bytes = JSON.writeValueAsBytes(snapshot);
        if (bytes.length > MAX_PAYLOAD) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Video snapshot exceeds resource limits");
        }
        return new Encoded(new String(bytes,StandardCharsets.UTF_8),digest(bytes));
    }

    VideoSnapshot decode(String payload, String expected) {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_PAYLOAD || !MessageDigest.isEqual(digest(bytes).getBytes(StandardCharsets.US_ASCII),
                expected.getBytes(StandardCharsets.US_ASCII))) {
            throw VideoFailure.permanent(VideoDtos.Failure.SNAPSHOT_INVALID);
        }
        try {
            return JSON.readValue(bytes,VideoSnapshot.class);
        } catch (RuntimeException e) {
            throw VideoFailure.permanent(VideoDtos.Failure.SNAPSHOT_INVALID);
        }
    }

    VideoDtos.Submit normalize(VideoDtos.Submit request) {
        var from = request.options();
        String locale = from.locale();
        if (!List.of("en","hi").contains(locale)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported cinematic language");
        }
        String language = from.messageLanguage() == null ? locale : from.messageLanguage();
        if (!List.of("en","hi","hi-Latn").contains(language)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported message language");
        }
        List<Long> ids = from.ceremonyIds();
        if (ids != null) {
            if (ids.size() > 30 || ids.stream().anyMatch(id -> id==null || id<=0)
                    || ids.stream().distinct().count()!=ids.size()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid cinematic ceremony selection");
            }
            ids = ids.stream().sorted().toList();
        }
        String closing = clean(from.closingText());
        String hashtag = MessageText.hashtag(clean(from.hashtagOverride()));
        if (!from.includeHashtag() && hashtag != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enable hashtags to use an override");
        }
        if (closing!=null && closing.codePointCount(0,closing.length())>150) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cinematic closing text must be at most 150 characters without control characters");
        }
        return new VideoDtos.Submit(new StoryboardDtos.Options(from.templateCode(),from.templateVersion(),locale,ids,
                from.includeHashtag(),language,hashtag,closing),request.snapshotFingerprint(),request.musicCode());
    }

    String requestHash(VideoDtos.Submit normalized) {
        return digest(JSON.writeValueAsBytes(normalized));
    }

    private String clean(String value) {
        if (value==null) return null;
        String lines = value.replace("\r\n","\n").replace('\r','\n');
        if (PlainText.hasUnsupportedControl(lines)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid video text");
        }
        String cleaned = PlainText.trim(PlainText.normalize(lines));
        return cleaned.isBlank() ? null : cleaned;
    }

    static String digest(byte[] bytes) {
        return HexFormat.of().formatHex(CinematicTemplateRegistry.sha256().digest(bytes));
    }
}
