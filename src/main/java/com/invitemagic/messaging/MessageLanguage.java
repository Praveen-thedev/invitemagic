package com.invitemagic.messaging;

import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

enum MessageLanguage {
    EN("en"), HI("hi"), HINGLISH("hi-Latn");

    private final String code;
    private final Locale locale;

    MessageLanguage(String code) {
        this.code = code;
        locale = Locale.forLanguageTag(code);
    }

    String code() { return code; }
    Locale locale() { return locale; }

    static MessageLanguage parse(String code) {
        for (var language : values()) {
            if (language.code.equals(code)) return language;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported message language");
    }
}
