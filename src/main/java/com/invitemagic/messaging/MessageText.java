package com.invitemagic.messaging;

import java.text.Normalizer;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class MessageText {
    static final int HASHTAG_LIMIT = 80;
    private static final String TAG_CHARACTERS = "[\\p{L}\\p{M}\\p{Nd}_]";
    private static final Pattern TAG = Pattern.compile(TAG_CHARACTERS + "+");
    private static final Pattern EDGE_SPACE = Pattern.compile("(?U)^\\s+|\\s+$");

    private MessageText() {}

    static String caption(String value) {
        return text(value, 3000, true, "Caption must contain 1 to 3000 Unicode characters");
    }

    static String story(String value) {
        return text(value, 500, false, "Story must contain at most 500 Unicode characters");
    }

    private static String text(String value, int limit, boolean required, String error) {
        String normalized = value == null ? "" : normalize(value.replace("\r\n", "\n").replace('\r', '\n'));
        if (normalized.codePoints().anyMatch(MessageText::invalidCodePoint)) {
            throw invalid("Message text contains unsupported control characters");
        }
        normalized = trim(normalized);
        if ((required && normalized.isEmpty()) || normalized.codePointCount(0, normalized.length()) > limit) {
            throw invalid(error);
        }
        return normalized;
    }

    private static boolean invalidCodePoint(int point) {
        int type = Character.getType(point);
        if (type == Character.SURROGATE || (Character.isISOControl(point) && point != '\n')) return true;
        // Joiners and emoji tag sequences are needed for valid Hindi and emoji text.
        return type == Character.FORMAT && point != 0x200C && point != 0x200D
                && !(point >= 0xE0020 && point <= 0xE007F);
    }

    static String hashtag(String value) {
        if (value == null) return null;
        String text = trim(normalize(value));
        String tag = text.startsWith("#") ? text.substring(1) : text;
        if (!validTag(tag)) throw invalid("Invalid wedding hashtag");
        return "#" + tag;
    }

    static boolean validTag(String tag) {
        return tag.codePointCount(0, tag.length()) <= HASHTAG_LIMIT
                && TAG.matcher(tag).matches() && tag.codePoints().anyMatch(Character::isLetterOrDigit);
    }

    static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC);
    }

    private static String trim(String value) {
        return EDGE_SPACE.matcher(value).replaceAll("");
    }

    static String shareText(String caption, String hashtag) {
        if (hashtag == null) return caption;
        var existing = Pattern.compile("(?<![\\p{L}\\p{M}\\p{Nd}_#])" + Pattern.quote(hashtag)
                + "(?!" + TAG_CHARACTERS + ")", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        return existing.matcher(caption).find() ? caption : caption + "\n\n" + hashtag;
    }

    private static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
