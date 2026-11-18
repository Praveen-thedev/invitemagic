package com.invitemagic.rendering;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public enum CardLanguage {
    EN("en"), HI("hi");

    private final String code;
    private final Locale locale;

    CardLanguage(String code) {
        this.code = code;
        this.locale = Locale.forLanguageTag(code);
    }

    public String code() { return code; }
    public Locale locale() { return locale; }

    public static CardLanguage from(String code) {
        if (code == null || code.equals("en")) return EN;
        if (code.equals("hi")) return HI;
        throw new IllegalArgumentException("Unsupported invitation language");
    }

    public String format(LocalDate date) {
        if (date == null) return "";
        return this == EN ? date.toString()
                : DateTimeFormatter.ofPattern("d MMMM uuuu", locale).format(date);
    }
}
