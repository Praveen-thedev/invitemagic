package com.invitemagic.cinematic;

import com.invitemagic.event.ceremony.CeremonyType;
import com.invitemagic.rendering.CinematicText;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import static com.invitemagic.cinematic.CinematicTemplate.*;
import static org.junit.jupiter.api.Assertions.*;

class CinematicEngineTests {
    private static final String BASE = "cinematic/ROYAL_PALACE_01/v1/";
    private static final ClassPathResource MANIFEST = new ClassPathResource(BASE+"template.json");
    private static final CinematicTemplateRegistry REGISTRY = new CinematicTemplateRegistry();
    private static final CinematicTemplateRegistry.Registered TEMPLATE = REGISTRY.find("ROYAL_PALACE_01",1);
    private final SceneResolver resolver = new SceneResolver();

    @Test void validatesRegistryPathsVocabularyTimingAndLicenses() throws Exception {
        String json = MANIFEST.getContentAsString(StandardCharsets.UTF_8);
        assertEquals(5,REGISTRY.catalog().size());
        assertEquals("शाही महल",REGISTRY.catalog().getFirst().displayNames().get("hi"));
        assertEquals(7,TEMPLATE.assets().size());
        assertTrue(new ClassPathResource("cinematic/LICENSES.md").exists());
        assertTrue(new ClassPathResource("fonts/OFL-Lora.txt").exists());
        assertTrue(new ClassPathResource("fonts/OFL-NotoSansDevanagari.txt").exists());
        assertEquals(400,assertThrows(ResponseStatusException.class,() -> REGISTRY.find("ROYAL_PALACE_01",2)).getStatusCode().value());

        var variants = List.of(
                json.replace("\"schemaVersion\": 1","\"schemaVersion\": 2"),
                json.replace("\"templateVersion\": 1","\"templateVersion\": 0"),
                json.replace("\"schemaVersion\": 1","\"schemaVersion\": 1, \"unexpected\": true"),
                json.replace("\"schemaVersion\": 1","\"schemaVersion\": 1, \"schemaVersion\": 1"),
                json.replace("\"CEREMONY\"","\"UNKNOWN\""),
                json.replace("\"CEREMONY\"","2"),
                json.replace("\"width\": 576","\"width\": 5000"),
                json.replace("\"key\": \"couple\"","\"key\": \"opening\""),
                json.replace("scenes/opening.svg","../opening.svg"),
                json.replace("scenes/opening.svg","scenes/missing.svg"),
                json.replace("image/svg+xml","image/png"),
                json.replace("\"durationMs\": 4000","\"durationMs\": 100"),
                json.replace("\"durationMs\": 550","\"durationMs\": 751"));
        for (String variation : variants) {
            assertNotEquals(json,variation);
            assertThrows(IllegalStateException.class,() -> new CinematicTemplateRegistry(new Resource[]{manifest(variation)}));
        }
        assertThrows(IllegalStateException.class,() -> new CinematicTemplateRegistry(new Resource[]{MANIFEST,MANIFEST}));
        var alternate = new CinematicTemplateRegistry(new Resource[]{manifest(json.replace("Royal Palace","Royal Palace II"))});
        assertNotEquals(TEMPLATE.digest(),alternate.find("ROYAL_PALACE_01",1).digest());
        var recolored = new ByteArrayResource(json.getBytes(StandardCharsets.UTF_8)) {
            @Override public Resource createRelative(String relativePath) throws IOException {
                Resource artwork = MANIFEST.createRelative(relativePath);
                if (!relativePath.equals("scenes/opening.svg")) return artwork;
                return new ByteArrayResource(artwork.getContentAsString(StandardCharsets.UTF_8)
                        .replace("#0a1426","#141d3b").getBytes(StandardCharsets.UTF_8));
            }
        };
        assertNotEquals(TEMPLATE.digest(),new CinematicTemplateRegistry(new Resource[]{recolored}).find("ROYAL_PALACE_01",1).digest());
    }

    @Test void rejectsActiveXmlForeignElementsAndExternalReferences() {
        var invalid = List.of(
                "<script>window.alert(1)</script>",
                "<foreignObject/>", "<image href=\"https://example.test/test.png\"/>",
                "<rect style=\"fill:url(https://example.test/paint)\"/>",
                "<rect fill=\"url(https://example.test/paint)\"/>",
                "<rect fill=\"url(#unknown)\"/>", "<rect onload=\"run()\"/>",
                "<?xml-stylesheet href=\"https://example.test/theme.css\"?>");
        for (String xml : invalid) {
            assertThrows(IllegalArgumentException.class,() -> TrustedCinematicSvg.validate(svg(xml)));
        }
        assertThrows(IllegalArgumentException.class,() -> TrustedCinematicSvg.validate((
                "<!DOCTYPE svg [<!ENTITY leak SYSTEM 'file:/tmp/private'>]>"+new String(svg("&leak;"),StandardCharsets.UTF_8))
                .getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class,() -> TrustedCinematicSvg.validate(svg("<g>".repeat(50)+"</g>".repeat(50))));
    }

    @Test void resolvesSelectionRepeatsFallbackAndOverlapWithoutSortingDates() {
        var rows = List.of(row(8,CeremonyType.RECEPTION,"Reception"),row(2,CeremonyType.WEDDING,"Night Wedding"),
                row(5,CeremonyType.WEDDING,"Day Wedding"),row(3,CeremonyType.CUSTOM,"Custom"));
        assertEquals(List.of(rows.get(0),rows.get(2)),WeddingSnapshotReader.select(rows,List.of(5L,8L)));
        assertEquals(List.of(),WeddingSnapshotReader.select(rows,List.of()));
        assertThrows(ResponseStatusException.class,() -> WeddingSnapshotReader.select(rows,List.of(2L,2L)));
        assertThrows(ResponseStatusException.class,() -> WeddingSnapshotReader.select(rows,List.of(99L)));

        var chosen = resolver.resolve(TEMPLATE.template(),snapshot("en",rows,null,null));
        assertEquals(List.of("opening","couple","ceremony-8","ceremony-2","ceremony-5","ceremony-3","closing"),
                chosen.storyboard().scenes().stream().map(StoryboardDtos.SceneManifest::sceneKey).toList());
        assertEquals(0,chosen.storyboard().scenes().getFirst().startMs());
        assertEquals(3450,chosen.storyboard().scenes().get(1).startMs());
        assertEquals("ceremony-evening",chosen.scenes().get(2).layoutAssetId());
        assertEquals("ceremony",chosen.scenes().get(5).layoutAssetId());
        assertFalse(chosen.scenes().getLast().text().containsKey(Slot.HASHTAG));
        assertEquals(chosen,resolver.resolve(TEMPLATE.template(),snapshot("en",rows,null,null)));

        var empty = resolver.resolve(TEMPLATE.template(),snapshot("hi",List.of(),"#शुभविवाह",null));
        assertEquals(4,empty.scenes().size());
        assertEquals("विवाह समारोह",empty.storyboard().scenes().get(2).title());
        assertEquals(18_350,empty.storyboard().totalDurationMs());
        assertEquals("#शुभविवाह",empty.scenes().getLast().text().get(Slot.HASHTAG));
        assertFalse(empty.scenes().get(2).text().containsKey(Slot.TIME));
        assertTrue(empty.scenes().getLast().text().get(Slot.CLOSING).contains("उपस्थिति"));
        var max = IntStream.rangeClosed(1,30).mapToObj(id -> row(id,CeremonyType.HALDI,"Haldi")).toList();
        assertEquals(34,resolver.resolve(TEMPLATE.template(),snapshot("en",max,null,null)).scenes().size());
    }

    @Test void retainsClustersAndValidatesOverflowWithActualFonts() {
        assertEquals("É · A",MonogramGenerator.generate("Éva","Aarav",Locale.ENGLISH));
        assertEquals("प्रि · क",MonogramGenerator.generate("प्रिया","कबीर",Locale.forLanguageTag("hi")));
        assertEquals("क",MonogramGenerator.generate("💌","कबीर",Locale.forLanguageTag("hi")));
        var mixed = CinematicText.prepare("प्रिया & Aarav");
        assertFalse(mixed.hasReplacement());
        assertEquals("प्रिया & Aarav",mixed.text());
        assertEquals("Love [?]",CinematicText.prepare("Love 💌").text());
        assertThrows(CinematicText.Overflow.class,() -> CinematicText.paths("Wide".repeat(150),Locale.ENGLISH,
                400,250,80,65,32,1));
    }

    @Test void rendersDistinctSafePngsAndCanExportSyntheticContactSheet() throws Exception {
        var renderer = new SceneRenderer();
        var english = resolver.resolve(TEMPLATE.template(),snapshot("en",List.of(row(1,CeremonyType.HALDI,"Garden Haldi")),
                "#AnayaAndKabir","Celebrate under the stars with us"));
        var hindi = resolver.resolve(TEMPLATE.template(),snapshot("hi",List.of(row(2,CeremonyType.RECEPTION,"संगीत भरी शाम")),
                "#साथसाथ","इस शाम की खुशियाँ हमारे साथ बाँटें"));
        var sheet = new BufferedImage(1120,820,BufferedImage.TYPE_INT_RGB);
        var graphics = sheet.createGraphics();
        graphics.setPaint(new Color(0x171321));
        graphics.fillRect(0,0,sheet.getWidth(),sheet.getHeight());
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        try {
            for (int row = 0; row < 2; row++) {
                var plan = row == 0 ? english : hindi;
                for (int column = 0; column < plan.scenes().size(); column++) {
                    var scene = plan.scenes().get(column);
                    byte[] png = renderer.render(TEMPLATE,scene,plan.storyboard().locale());
                    var image = ImageIO.read(new ByteArrayInputStream(png));
                    assertEquals(576,image.getWidth(),scene.manifest().sceneKey());
                    assertEquals(1024,image.getHeight(),scene.manifest().sceneKey());
                    assertNotEquals(image.getRGB(20,55),image.getRGB(400,650));
                    graphics.drawImage(image,16+column*224,14+row*410,208,370,null);
                }
            }
        } finally {
            graphics.dispose();
        }
        String destination = System.getProperty("cinematic.contactSheet");
        if (destination != null) ImageIO.write(sheet,"png",Path.of(destination).toFile());

        var literal = resolver.resolve(TEMPLATE.template(),snapshot("en",List.of(),null,"<svg>& Pi"));
        assertTrue(renderer.render(TEMPLATE,literal.scenes().getLast(),"en").length>10_000);
    }

    @Test void boundsConcurrencyAndReturnsPermitsAfterOverflow() {
        var renderer = new SceneRenderer();
        var semaphore = (Semaphore) ReflectionTestUtils.getField(renderer,"capacity");
        var plan = resolver.resolve(TEMPLATE.template(),snapshot("en",List.of(),null,null));
        assertNotNull(semaphore);
        assertTrue(semaphore.tryAcquire(2));
        try {
            assertEquals(HttpStatus.TOO_MANY_REQUESTS,assertThrows(ResponseStatusException.class,
                    () -> renderer.render(TEMPLATE,plan.scenes().getFirst(),"en")).getStatusCode());
        } finally {
            semaphore.release(2);
        }
        var excessive = resolver.resolve(TEMPLATE.template(),snapshot("en",List.of(),null,"ABCDEFGHIJKLMNOPQRSTUVWXYZ".repeat(30)));
        assertEquals(HttpStatus.BAD_REQUEST,assertThrows(ResponseStatusException.class,
                () -> renderer.render(TEMPLATE,excessive.scenes().getLast(),"en")).getStatusCode());
        assertEquals(2,semaphore.availablePermits());
    }

    private static Resource manifest(String json) {
        return new ByteArrayResource(json.getBytes(StandardCharsets.UTF_8)) {
            @Override public Resource createRelative(String relativePath) throws IOException {
                return MANIFEST.createRelative(relativePath);
            }
        };
    }

    private static byte[] svg(String contents) {
        return ("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 1080 1920\">"+contents+"</svg>")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static WeddingRenderSnapshot.Ceremony row(long id, CeremonyType type, String title) {
        return new WeddingRenderSnapshot.Ceremony(id,type,title,LocalDate.of(2099,2,14),"17:00","19:30","Palace Garden",null);
    }

    private static WeddingRenderSnapshot snapshot(String locale, List<WeddingRenderSnapshot.Ceremony> rows, String hashtag,String closing) {
        boolean hindi = "hi".equals(locale);
        return new WeddingRenderSnapshot("ROYAL_PALACE_01",1,locale,hindi?"अनाया":"Anaya",hindi?"कबीर":"Kabir",LocalDate.of(2099,2,15),
                hindi?"सूर्य महल":"Surya Palace",hindi?"जयपुर":"Jaipur",rows,hashtag,closing,"synthetic");
    }
}
