package com.invitemagic.validation;

import java.text.Normalizer;
import java.util.regex.Pattern;

/** Shared Unicode primitives for user-supplied plain text. */
public final class PlainText {
    private static final Pattern EDGE_SPACE = Pattern.compile("(?U)^\\s+|\\s+$");

    private PlainText() {}

    public static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC);
    }

    public static String trim(String value) {
        return EDGE_SPACE.matcher(value).replaceAll("");
    }

    public static boolean hasUnsupportedControl(String value) {
        return value.codePoints().anyMatch(PlainText::invalidCodePoint);
    }

    private static boolean invalidCodePoint(int point) {
        int type = Character.getType(point);
        if (type == Character.SURROGATE || (Character.isISOControl(point) && point != '\n')) return true;
        // Preserve Indic shaping joiners and emoji tag sequences.
        return type == Character.FORMAT && point != 0x200C && point != 0x200D
                && !(point >= 0xE0020 && point <= 0xE007F);
    }
}
