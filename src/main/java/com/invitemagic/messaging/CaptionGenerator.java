package com.invitemagic.messaging;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

@Component
class CaptionGenerator {
    private final MessageSource messages;

    CaptionGenerator(MessageSource messages) {
        this.messages = messages;
    }

    String generate(String bride, String groom, LocalDate date, String venue, String city,
            MessageLanguage language, MessageTone tone, boolean emojis, String story) {
        var parts = new ArrayList<String>();
        boolean bothNames = present(bride) && present(groom);
        String heading = bothNames ? text(language, "caption." + tone.name(), groom, bride)
                : text(language, "caption.fallback");
        parts.add(emojis ? heading + " 💌" : heading);

        var details = new ArrayList<String>();
        if (date != null) {
            var formatter = language == MessageLanguage.HINGLISH
                    ? DateTimeFormatter.ofPattern("d MMMM uuuu", java.util.Locale.ENGLISH)
                    : DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(language.locale());
            details.add(text(language, "caption.date", formatter.format(date)));
        }
        if (present(venue)) {
            details.add(text(language, "caption.venue", present(city) ? venue + ", " + city : venue));
        } else if (present(city)) {
            details.add(text(language, "caption.venue", city));
        }
        if (!details.isEmpty()) parts.add(String.join("\n", details));
        if (present(story)) parts.add(story);
        return String.join("\n\n", parts);
    }

    private String text(MessageLanguage language, String key, Object... values) {
        return messages.getMessage(key, values, language.locale());
    }

    private static boolean present(String text) {
        return text != null && !text.isBlank();
    }
}
