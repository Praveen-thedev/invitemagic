package com.invitemagic.cinematic;

import java.text.BreakIterator;
import java.util.Locale;

public final class MonogramGenerator {
    private MonogramGenerator() {}

    public static String generate(String bride, String groom, Locale locale) {
        String first = initial(bride, locale);
        String second = initial(groom, locale);
        return first.isEmpty() ? second : second.isEmpty() ? first : first + " · " + second;
    }

    private static String initial(String name, Locale locale) {
        if (name == null || name.isBlank()) return "";
        var iterator = BreakIterator.getCharacterInstance(locale);
        iterator.setText(name);
        int start = iterator.first();
        for (int end = iterator.next(); end != BreakIterator.DONE; start = end, end = iterator.next()) {
            String grapheme = name.substring(start,end);
            if (grapheme.codePoints().anyMatch(Character::isLetter)) return grapheme.toUpperCase(Locale.ROOT);
        }
        return "";
    }
}
