package com.invitemagic.messaging;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class MessageGenerationTests {
    @Test void suggestionsAreOrderedBoundedAndKeepUnicodeGraphemes() {
        assertEquals(List.of("#RahulWedsPriya", "#RahulPriyaWedding", "#RahulPriya", "#PriyaRahul", "#RPWedding", "#RP"),
                HashtagGenerator.suggest(" Pri-ya ", "Rahul!", MessageLanguage.EN));
        var hindi = HashtagGenerator.suggest("प्रिया", "श्री", MessageLanguage.HI);
        assertEquals("#श्रीसंगप्रिया", hindi.getFirst());
        assertTrue(hindi.contains("#श्रीप्रिविवाह"));
        var repeated = HashtagGenerator.suggest("Sam", "Sam", MessageLanguage.HINGLISH);
        assertEquals(repeated.size(), new HashSet<>(repeated).size());
        assertTrue(repeated.size() <= 8);
        assertTrue(HashtagGenerator.suggest("🎉", "😀", MessageLanguage.EN).isEmpty());
        assertEquals(List.of("#RPWedding", "#RP"),
                HashtagGenerator.suggest("P".repeat(150), "R".repeat(150), MessageLanguage.EN));
    }

    @Test void normalizesTextWithoutCountingUtf16UnitsOrRemovingJoiners() {
        assertEquals("क\u094D\u200Dष\n👩‍❤️‍👩", MessageText.caption("  क\u094D\u200Dष\r\n👩‍❤️‍👩  "));
        assertEquals(3000, MessageText.caption("😀".repeat(3000)).codePointCount(0, 6000));
        assertThrows(ResponseStatusException.class, () -> MessageText.caption("😀".repeat(3001)));
        assertThrows(ResponseStatusException.class, () -> MessageText.caption(" \n "));
        assertThrows(ResponseStatusException.class, () -> MessageText.caption("x\u202Ey"));
        assertThrows(ResponseStatusException.class, () -> MessageText.caption("text\tdata"));
        assertEquals("", MessageText.story(null));
        assertEquals(1000, MessageText.story("😀".repeat(500)).length());
        assertThrows(ResponseStatusException.class, () -> MessageText.story("😀".repeat(501)));
    }

    @Test void validatesCanonicalHashtagsAndAppendsOneWholeTag() {
        assertEquals("#Café_प्रिया1", MessageText.hashtag(" #Cafe\u0301_प्रिया1 "));
        assertEquals("#" + "𐐀".repeat(80), MessageText.hashtag("𐐀".repeat(80)));
        for (String invalid : List.of("", "##Party", "Two words", "A-B", "#🎉", "___", "\u093F", "x".repeat(81))) {
            assertThrows(ResponseStatusException.class, () -> MessageText.hashtag(invalid), invalid);
        }
        assertEquals("Join us #Party!", MessageText.shareText("Join us #Party!", "#party"));
        assertEquals("Join us #PartyLater\n\n#Party", MessageText.shareText("Join us #PartyLater", "#Party"));
        assertEquals("Join us", MessageText.shareText("Join us", null));
    }

    @Test void allLanguageAndToneCombinationsUseOnlyGivenDetails() {
        var source = new ResourceBundleMessageSource();
        source.setBasename("messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        var generator = new CaptionGenerator(source);
        var output = new HashSet<String>();
        for (var language : MessageLanguage.values()) {
            for (var tone : MessageTone.values()) {
                String caption = generator.generate("प्रिया", "Rahul {1}", LocalDate.of(2099, 2, 15),
                        "क्षेत्र Hall", null, language, tone, false, "A note from us");
                assertTrue(caption.contains("Rahul {1}"), caption);
                assertTrue(caption.contains("प्रिया"), caption);
                assertTrue(caption.contains("क्षेत्र Hall"), caption);
                assertTrue(caption.contains("2099"), caption);
                assertTrue(caption.endsWith("A note from us"), caption);
                assertFalse(caption.contains("null") || caption.contains("💌") || caption.contains("RSVP"), caption);
                assertTrue(output.add(caption), caption);
            }
        }
        assertEquals("Please join us for our wedding celebration.", generator.generate(null, "Rahul", null,
                null, null, MessageLanguage.EN, MessageTone.ROYAL, false, null));
        String hinglish = generator.generate("Priya", "Rahul", null, null, null,
                MessageLanguage.HINGLISH, MessageTone.SIMPLE, true, null);
        assertEquals("Rahul aur Priya ki shaadi mein zaroor aaiye. 💌", hinglish);
    }
}
