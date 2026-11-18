package com.invitemagic.rendering;

import com.invitemagic.event.WeddingEvent;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.nio.file.Path;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class LocalizedRenderingTests {
    @TempDir Path work;

    @Test void hindiSampleAndMixedScriptCardUseOutlinesAndKeepTheSamePixelsInPdf() throws Exception {
        var svg = new SvgTemplateRenderer();
        String hindi = svg.renderPreview("ROYAL_GOLD", CardLanguage.HI);
        assertTrue(hindi.contains("<title>प्रिया</title>"));
        assertTrue(hindi.contains("<title>श्री अर्जुन</title>"));
        assertTrue(hindi.contains("क्षेत्र सभागार"));
        assertTrue(hindi.contains("15 फ़रवरी 2027") || hindi.contains("15 फरवरी 2027"));
        assertFalse(hindi.contains("<text"));
        String english = svg.renderPreview("ROYAL_GOLD", CardLanguage.EN);
        assertTrue(english.contains("Wedding Invitation"));
        assertFalse(english.contains("विवाह"));

        var wedding = new WeddingEvent(null, "श्री प्रिया & Family <सिंह>", "अर्जुन Kumar",
                LocalDate.of(2099, 2, 15), "क्षेत्र & Hall", "नई दिल्ली");
        String mixed = svg.render("ROYAL_GOLD", wedding.getBrideName(), wedding.getGroomName(),
                CardLanguage.EN.format(wedding.getWeddingDate()), wedding.getVenue(), CardLanguage.EN);
        assertTrue(mixed.contains("श्री प्रिया &amp; Family &lt;सिंह&gt;"));
        assertTrue(mixed.contains("Wedding Invitation"));

        var renderer = new InvitationRenderer(svg);
        for (CardLanguage language : CardLanguage.values()) {
            var files = renderer.render(wedding, 1L, "ROYAL_GOLD", work.resolve(language.code()), language);
            var png = ImageIO.read(files.png().toFile());
            try (var pdf = Loader.loadPDF(files.pdf().toFile())) {
                assertEquals(1, pdf.getNumberOfPages());
                var resources = pdf.getPage(0).getResources();
                var name = resources.getXObjectNames().iterator().next();
                var embedded = assertInstanceOf(PDImageXObject.class, resources.getXObject(name)).getImage();
                int width = png.getWidth(), height = png.getHeight();
                assertEquals(width, embedded.getWidth());
                assertEquals(height, embedded.getHeight());
                assertArrayEquals(png.getRGB(0, 0, width, height, null, 0, width),
                        embedded.getRGB(0, 0, width, height, null, 0, width));
            }
        }
    }
}
