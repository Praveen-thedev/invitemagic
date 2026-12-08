package com.invitemagic.microsite;

import com.invitemagic.validation.PlainText;
import java.net.URI;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class MicrositeModels {
    enum Theme { ROYAL_PALACE, FLORAL_ROMANCE, DIVINE_HERITAGE, BLACK_GOLD, MODERN_ELEGANCE }

    record Draft(String slug, Theme theme, String locale, boolean names, boolean date, boolean venue,
            String mapUrl, List<Long> ceremonies, boolean ceremonyVenues, boolean ceremonyDirections,
            String story, String closing, String hashtag, String countdownTime, String countdownZone,
            boolean card, String videoJob, boolean rsvp) {
        Draft normalized() {
            if (theme == null || !Set.of("en", "hi").contains(Objects.toString(locale, "")) || !validSlug(slug)) throw invalid();
            if (ceremonies == null || ceremonies.size() > 30 || ceremonies.stream().anyMatch(id -> id == null || id < 1)
                    || new HashSet<>(ceremonies).size() != ceremonies.size()) throw invalid();
            String time = text(countdownTime, 5, false);
            String zone = text(countdownZone, 80, false);
            if (time != null && (!date || !time.matches("[0-9]{2}:[0-9]{2}")
                    || zone == null || !ZoneId.getAvailableZoneIds().contains(zone))) throw invalid();
            if (time != null) try { LocalTime.parse(time); } catch (DateTimeException e) { throw invalid(); }
            String tag = text(hashtag, 80, false);
            if (tag != null && !tag.matches("#[\\p{L}\\p{M}\\p{N}_]+")) throw invalid();
            if (videoJob != null && !isUuid(videoJob)) throw invalid();
            String map = text(mapUrl, 2048, false);
            if (map != null && (!venue || safeMap(map) == null)) throw invalid();
            if (ceremonyDirections && !ceremonyVenues) throw invalid();
            return new Draft(slug, theme, locale, names, date, venue, map, List.copyOf(ceremonies), ceremonyVenues,
                    ceremonyDirections, text(story, 2000, true), text(closing, 150, false), tag,
                    time, time == null ? null : zone, card, videoJob, rsvp);
        }
    }

    record Save(Long version, Draft draft) {}
    record Publish(Long version, String fingerprint) {}
    record Revoke(Long version) {}
    record Site(long invitationId, String slug, long version, Draft draft, boolean slugLocked, String active) {}
    record Publication(String id, long invitationId, long version, String requestDigest, Content content,
            String cardVersion, String videoJob, String videoDigest, Instant publishedAt) {}
    record Venue(String name, String address, String city, String mapUrl) {}
    record Ceremony(String title, LocalDate date, String start, String end, Venue venue) {}
    record Content(Theme theme, int themeVersion, String locale, String bride, String groom, LocalDate date,
            Instant countdown, String countdownZone, Venue venue, List<Ceremony> schedule, String story, String closing,
            String hashtag, boolean card, boolean video, boolean rsvp) {}
    record State(long version, Draft draft, String suggestedSlug, boolean slugLocked, String publicUrl,
            Instant publishedAt, boolean liveRsvp, boolean cardReady) {}
    record Preview(Content content, String fingerprint, String privateImage, String privatePdf, String privateVideo) {}
    record Published(Content content, String revision) {}
    record PublishResult(long version, String revision, String publicUrl, Instant publishedAt) {}
    record GuestEligibility(int seats) {}

    private static final Set<String> RESERVED = Set.of("admin", "api", "account", "assets", "guest", "help", "invite",
            "invitemagic", "login", "new", "preview", "register", "settings", "studio", "support", "wedding", "weddings");
    private static final Pattern ENCODED_CONTROL = Pattern.compile("(?i)%(?:[01][0-9a-f]|7f)");

    static boolean validSlug(String value) {
        return value != null && value.length() >= 3 && value.length() <= 64
                && value.matches("[a-z0-9]+(?:-[a-z0-9]+)*") && !RESERVED.contains(value);
    }

    static boolean isUuid(String value) {
        return value != null && value.matches("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");
    }

    static String safeMap(String value) {
        if (value == null || value.length() > 2048 || ENCODED_CONTROL.matcher(value).find()) return null;
        try {
            URI uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getRawUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443) ? uri.toASCIIString() : null;
        } catch (IllegalArgumentException e) { return null; }
    }

    private static String text(String value, int maximum, boolean multiline) {
        if (value == null) return null;
        String normalized = PlainText.normalize(value.replace("\r\n", "\n").replace('\r', '\n'));
        if (PlainText.hasUnsupportedControl(normalized) || (!multiline && normalized.contains("\n"))) throw invalid();
        normalized = PlainText.trim(normalized);
        if (normalized.codePointCount(0, normalized.length()) > maximum) throw invalid();
        return normalized.isEmpty() ? null : normalized;
    }

    static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid wedding website settings"); }
    static ResponseStatusException stale() { return new ResponseStatusException(HttpStatus.CONFLICT, "Wedding website changed; refresh and preview again"); }
    static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Wedding website unavailable"); }
}
