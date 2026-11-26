package com.invitemagic.messaging;

import com.invitemagic.validation.PlainText;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class HashtagGenerator {
    private static final Pattern GRAPHEME = Pattern.compile("\\X");
    private static final Pattern UNSAFE = Pattern.compile("[^\\p{L}\\p{M}\\p{Nd}]");
    private static final Pattern LEADING_MARKS = Pattern.compile("^\\p{M}+");

    private HashtagGenerator() {}

    static List<String> suggest(String bride, String groom, MessageLanguage language) {
        String first = clean(groom);
        String second = clean(bride);
        if (first.isEmpty() || second.isEmpty()) return List.of();

        String join = switch (language) {
            case EN -> "Weds";
            case HI -> "संग";
            case HINGLISH -> "Aur";
        };
        String suffix = switch (language) {
            case EN -> "Wedding";
            case HI -> "विवाह";
            case HINGLISH -> "KiShaadi";
        };
        String initials = initial(first) + initial(second);
        var seen = new LinkedHashSet<String>();
        return List.of(first + join + second, first + second + suffix, first + second,
                second + first, initials + suffix, initials).stream()
                .map(PlainText::normalize)
                .filter(MessageText::validTag)
                .filter(candidate -> seen.add(candidate.toLowerCase(Locale.ROOT)))
                .map(candidate -> "#" + candidate)
                .toList();
    }

    private static String clean(String name) {
        if (name == null) return "";
        String letters = UNSAFE.matcher(PlainText.normalize(name)).replaceAll("");
        return LEADING_MARKS.matcher(letters).replaceFirst("");
    }

    private static String initial(String name) {
        var matcher = GRAPHEME.matcher(name);
        return matcher.find() ? matcher.group() : "";
    }
}
