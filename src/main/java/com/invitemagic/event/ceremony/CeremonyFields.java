package com.invitemagic.event.ceremony;

import com.invitemagic.validation.PlainText;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.net.URI;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Embeddable
record CeremonyFields(
        @Enumerated(EnumType.STRING) @Column(name = "ceremony_type", length = 40, nullable = false) CeremonyType type,
        @Column(length = 150, nullable = false) String title,
        @Column(name = "ceremony_date", nullable = false) LocalDate date,
        @Column(name = "start_time") LocalTime start,
        @Column(name = "end_time") LocalTime end,
        @Column(name = "venue_name", length = 255) String venue,
        @Column(name = "venue_address", length = 500) String address,
        @Column(length = 150) String city,
        @Column(name = "map_url", length = 2048) String map,
        @Column(name = "dress_code", length = 150) String dress,
        @Column(columnDefinition = "text") String description,
        @Column(name = "theme_code", length = 50) String theme) {

    private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final Pattern TIME = Pattern.compile("[0-9]{2}:[0-9]{2}");
    private static final Pattern THEME = Pattern.compile("[A-Za-z0-9_-]+");
    private static final Pattern ENCODED_CONTROLS = Pattern.compile("(?i)%(?:[01][0-9a-f]|7f)");

    static CeremonyFields from(CeremonyDtos.Write request) {
        CeremonyType type;
        try {
            type = CeremonyType.valueOf(request.ceremonyType() == null ? "" : request.ceremonyType());
        } catch (IllegalArgumentException e) {
            throw invalid("Unsupported ceremony type");
        }
        String title = text(request.title(), 150, false);
        if (title == null) throw invalid("Ceremony title is required");
        LocalDate date = date(request.ceremonyDate());
        LocalTime start = time(request.startTime());
        LocalTime end = time(request.endTime());
        if (end != null && (start == null || !end.isAfter(start))) {
            throw invalid("Ceremony end time must be later than the start time on the same date");
        }
        String map = text(request.mapUrl(), 2048, false);
        if (map != null && !safeMap(map)) throw invalid("Ceremony map URL must be an absolute HTTPS link without credentials");
        String theme = text(request.themeCode(), 50, false);
        if (theme != null && !THEME.matcher(theme).matches()) throw invalid("Invalid ceremony theme code");
        return new CeremonyFields(type, title, date, start, end, text(request.venueName(), 255, false),
                text(request.venueAddress(), 500, true), text(request.city(), 150, false), map,
                text(request.dressCode(), 150, false), text(request.description(), 2000, true), theme);
    }

    private static String text(String input, int limit, boolean multiline) {
        if (input == null) return null;
        String value = PlainText.normalize(input.replace("\r\n", "\n").replace('\r', '\n'));
        if (PlainText.hasUnsupportedControl(value) || (!multiline && value.indexOf('\n') >= 0)) {
            throw invalid("Ceremony text contains unsupported control characters");
        }
        value = PlainText.trim(value);
        if (value.codePointCount(0, value.length()) > limit) {
            throw invalid("Ceremony field exceeds its character limit");
        }
        return value.isEmpty() ? null : value;
    }

    private static LocalDate date(String value) {
        try {
            if (value != null && DATE.matcher(value).matches()) {
                LocalDate date = LocalDate.parse(value);
                if (date.getYear() >= 1000) return date;
            }
        } catch (DateTimeParseException ignored) { /* Report a localized validation error. */ }
        throw invalid("Ceremony date must be a valid date in YYYY-MM-DD format");
    }

    private static LocalTime time(String value) {
        value = text(value, 5, false);
        if (value == null) return null;
        try {
            if (TIME.matcher(value).matches()) return LocalTime.parse(value);
        } catch (DateTimeParseException ignored) { /* Report a localized validation error. */ }
        throw invalid("Ceremony time must be in HH:mm format");
    }

    private static boolean safeMap(String value) {
        try {
            URI uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getRawUserInfo() == null && !ENCODED_CONTROLS.matcher(value).find();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
