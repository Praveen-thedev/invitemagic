package com.invitemagic.cinematic;

import com.invitemagic.event.WeddingEvent;
import com.invitemagic.event.ceremony.CeremonyType;
import com.invitemagic.rendering.CardLanguage;
import com.invitemagic.rendering.InvitationRenderer;
import com.invitemagic.rendering.SvgTemplateRenderer;
import com.invitemagic.cinematic.PremiumFamilies.Family;
import com.invitemagic.storage.AssetStorageProperties;
import com.invitemagic.storage.LocalAssetStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.awt.Color;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PremiumCollectionTests {
    private static final List<String> CARDS=List.of("ROYAL_PALACE_CARD","FLORAL_ROMANCE_CARD","DIVINE_HERITAGE_CARD",
            "BLACK_GOLD_CARD","MODERN_ELEGANCE_CARD");
    private static final LocalDate DATE=LocalDate.of(2099,2,15);
    @TempDir Path temporary;

    @Test void rendersBilingualCardsAndEveryChapterInTheExistingEngines() throws Exception {
        var registry=new CinematicTemplateRegistry();
        var svg=new SvgTemplateRenderer();
        var cardRenderer=new InvitationRenderer(svg);
        var resolver=new SceneResolver();
        var scenes=new SceneRenderer();
        Path output=output();
        var allCards=new ArrayList<Shot>();
        for(var family:families()) {
            var template=registry.find(family.cinematicCode(),family.cinematicVersion());
            assertEquals(template.digest(),new CinematicTemplateRegistry().find(family.cinematicCode(),1).digest());
            assertEquals(family.names(),template.template().displayNames());
            assertThrows(ResponseStatusException.class,()->registry.find(family.cinematicCode(),999));
            if(!family.cinematicCode().equals("ROYAL_PALACE_01"))
                assertEquals(CeremonyType.values().length,template.template().ceremonyLayouts().size());
            var contact=new ArrayList<Shot>();
            for(String language:List.of("en","hi")) {
                var snapshot=snapshot(family,language,allEvents(language));
                var cardLanguage=CardLanguage.from(language);
                var card=new WeddingEvent(null,snapshot.bride(),snapshot.groom(),DATE,snapshot.primaryVenue(),snapshot.primaryCity());
                long start=System.nanoTime();
                var cardFiles=cardRenderer.render(card,1L,family.cardCode(),
                        Files.createDirectories(output.resolve(family.art()).resolve(language)),cardLanguage);
                var image=ImageIO.read(cardFiles.png().toFile());
                assertEquals(1080,image.getWidth());
                assertEquals(1350,image.getHeight());
                try(var pdf=Loader.loadPDF(cardFiles.pdf().toFile())) {
                    assertEquals(1,pdf.getNumberOfPages());
                    assertTrue(new org.apache.pdfbox.rendering.PDFRenderer(pdf).renderImage(0,.3f).getWidth()>0);
                }
                allCards.add(new Shot(family.names().get("en")+" · "+language,image));
                long cardMillis=elapsed(start);
                var plan=resolver.resolve(template.template(),snapshot);
                assertTrue(plan.scenes().stream().noneMatch(row->row.manifest().kind()==CinematicTemplate.SceneKind.PRIMARY_WEDDING));
                var fallback=resolver.resolve(template.template(),snapshot(family,language,List.of())).scenes().stream()
                        .filter(row->row.manifest().kind()==CinematicTemplate.SceneKind.PRIMARY_WEDDING).findFirst().orElseThrow();
                var chapters=new ArrayList<>(plan.scenes());
                chapters.add(chapters.size()-1,fallback);
                start=System.nanoTime();
                for(var chapter:chapters) {
                    var preview=ImageIO.read(new ByteArrayInputStream(scenes.render(template,chapter,language)));
                    assertEquals(576,preview.getWidth());
                    assertEquals(1024,preview.getHeight());
                    contact.add(new Shot(language+" · "+chapter.manifest().sceneKey(),preview));
                }
                System.out.printf(Locale.ROOT,"COLLECTION_STILLS family=%s lang=%s card_pdf_ms=%d scenes=%d previews_ms=%d png_bytes=%d pdf_bytes=%d%n",
                        family.art(),language,cardMillis,chapters.size(),elapsed(start),Files.size(cardFiles.png()),Files.size(cardFiles.pdf()));
            }
            sheet(output.resolve(family.art()+"-scenes.jpg"),contact,6,145,258);
        }
        sheet(output.resolve("collection-cards.jpg"),allCards,families().size()*2,145,181);
    }

    @Test void encodesAndFullyDecodesSelectedCollectionSamples() throws Exception {
        String directory=System.getProperty("premium.samples");
        assumeTrue(directory!=null,"Set premium.samples to run the collection media acceptance benchmark");
        String encoder=System.getenv("INVITEMAGIC_VIDEO_TEST_FFMPEG"),probe=System.getenv("INVITEMAGIC_VIDEO_TEST_FFPROBE");
        assertNotNull(encoder);assertNotNull(probe);
        var processes=new MediaProcessRunner();
        var limits=new VideoProperties(true,encoder,probe,180,104857600L,1073741824L,2,20,2,900,3,60,15);
        var tools=new VideoTools(limits,processes);
        assertTrue(tools.available());
        var metrics=new SimpleMeterRegistry();
        var assets=new LocalAssetStore(new AssetStorageProperties("local",temporary.toString(),temporary.toString(),
                temporary.toString(),true,true,20_971_520,10_000_000,0,0,100,5000,5,false,false),metrics);
        var disk=new VideoDisk(assets,limits,metrics);
        var registry=new CinematicTemplateRegistry();
        var music=new VideoMusic();
        var resolver=new SceneResolver();
        var plans=new VideoPlans(registry,null,resolver,music);
        var json=JsonMapper.builder().build();
        var renderer=new VideoFrameEncoder(plans,limits,music,new SceneRenderer(),tools,disk,processes,new VideoVerifier(processes,tools,limits,json));
        for(var family:families()) for(String language:System.getProperty("premium.languages","en,hi").split(",")) {
            var template=registry.find(family.cinematicCode(),1);
            var snapshot=snapshot(family,language,List.of(event(1,CeremonyType.HALDI,language)));
            var plan=resolver.resolve(template.template(),snapshot);
            var frozen=plans.freeze(template,plan,language,"hi".equals(language)?"PALACE_DUSK_V1":null,180);
            var key=UUID.randomUUID().toString();
            var work=disk.createAttempt(key);
            long deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(4);
            var control=new VideoEncoder.Control() {
                @Override public void check(){if(System.nanoTime()>deadline)throw new AssertionError("Media deadline exceeded");}
                @Override public void update(VideoDtos.Phase phase,int progress){check();}
            };
            long start=System.nanoTime();
            var metadata=renderer.encode(frozen,work,control);
            long wall=elapsed(start);
            assertEquals(VideoTimeline.of(frozen,180).frames(),metadata.frameCount());
            assertEquals("hi".equals(language)?"aac":null,metadata.audioCodec());
            var decoded=processes.run(tools.encoder(),List.of("-v","error","-xerror","-nostdin","-protocol_whitelist","file,pipe",
                    "-threads","2","-i",VideoDisk.OUTPUT,"-map","0:v:0","-map","0:a?","-f","null","-"),work,control::check,null);
            assertEquals(0,decoded.exit());
            var inspection=processes.run(tools.probe(),List.of("-v","error","-protocol_whitelist","file,pipe","-count_frames",
                    "-show_streams","-show_format","-of","json",VideoDisk.OUTPUT),work,control::check,null);
            assertEquals(0,inspection.exit());
            assertEquals(metadata.frameCount(),Integer.parseInt(json.readTree(inspection.stdout()).path("streams").get(0).path("nb_read_frames").asText()));
            String stem=family.art()+"-"+language;
            Files.copy(work.resolve(VideoDisk.OUTPUT),output().resolve(stem+".mp4"),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.writeString(output().resolve(stem+"-ffprobe.json"),inspection.stdout());
            long bytes;
            try(var files=Files.list(work)){bytes=0;for(var file:files.toList())bytes+=Files.size(file);}
            System.out.printf(Locale.ROOT,"COLLECTION_VIDEO family=%s lang=%s scenes=%d frames=%d ms=%d bytes=%d work_bytes=%d encode_ms=%d%n",
                    family.art(),language,plan.scenes().size(),metadata.frameCount(),metadata.durationMs(),metadata.byteCount(),bytes,wall);
            disk.cleanup(key,false);
            assertEquals(template.digest(),new CinematicTemplateRegistry().find(family.cinematicCode(),1).digest());
            assertDoesNotThrow(()->plans.pinned(frozen));
        }
    }

    @Test void longMixedTextFitsOrReturnsTheExistingBadRequestShape() {
        var svg=new SvgTemplateRenderer();
        for(var family:families()) {
            var generated=svg.render(family.cardCode(),"अनन्या सौम्या श्रीवास्तव","Arjun देव मल्होत्रा","15 February 2099",
                    "Surya Palace and Gardens, Old City Road, Jaipur",CardLanguage.HI);
            assertFalse(generated.contains("{{"));
            var overflow=assertThrows(ResponseStatusException.class,()->svg.render(family.cardCode(),
                    "अ".repeat(600),"Arjun","Tomorrow","Palace",CardLanguage.HI));
            assertEquals(400,overflow.getStatusCode().value());
        }
    }

    private Path output() throws Exception {
        return Files.createDirectories(Path.of(System.getProperty("premium.samples",temporary.toString())));
    }
    private static List<Family> families() {
        String selected=System.getProperty("premium.family");
        var result=CARDS.stream().map(PremiumFamilies::forCard).filter(f->selected==null||selected.equals(f.art())).toList();
        assertFalse(result.isEmpty(),"Expected a collection family");
        return result;
    }
    private static List<WeddingRenderSnapshot.Ceremony> allEvents(String locale) {
        var types=CeremonyType.values();
        var list=new ArrayList<>(IntStream.range(0,types.length).mapToObj(i->event(i+1,types[i],locale)).toList());
        list.add(event(20,CeremonyType.HALDI,locale));
        return list;
    }
    private static WeddingRenderSnapshot.Ceremony event(int id,CeremonyType type,String locale) {
        String[] hindi={"सगाई","मेहंदी","आँगन की हल्दी","तिलक","संगीत","विवाह समारोह","स्वागत समारोह","परिवार का मिलन"};
        String title="hi".equals(locale)?hindi[type.ordinal()]:type==CeremonyType.CUSTOM?"Family gathering":
                type.name().charAt(0)+type.name().substring(1).toLowerCase(Locale.ROOT);
        return new WeddingRenderSnapshot.Ceremony(id,type,title,DATE.minusDays(1),"17:00","18:30",
                "hi".equals(locale)?"सूर्य महल का उद्यान":"Surya Palace Garden",null);
    }
    private static WeddingRenderSnapshot snapshot(Family family,String locale,List<WeddingRenderSnapshot.Ceremony> events) {
        boolean hindi="hi".equals(locale);
        return new WeddingRenderSnapshot(family.cinematicCode(),1,locale,hindi?"अनाया श्रीवास्तव":"Anaya Sharma",
                hindi?"कबीर देव":"Kabir Dev",DATE,hindi?"सूर्य महल":"Surya Palace",hindi?"जयपुर":"Jaipur",events,
                hindi?"#अनायाऔरकबीर":"#AnayaAndKabir",null,"a".repeat(64));
    }
    private static long elapsed(long start){return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);}
    private record Shot(String label,BufferedImage pixels) {}
    private static void sheet(Path path,List<Shot> shots,int columns,int width,int height) throws Exception {
        int stride=width+16,row=height+37;
        var contact=new BufferedImage(columns*stride+16,((shots.size()+columns-1)/columns)*row+16,BufferedImage.TYPE_INT_RGB);
        var graphics=contact.createGraphics();
        try {
            graphics.setColor(new Color(247,242,233));graphics.fillRect(0,0,contact.getWidth(),contact.getHeight());
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,12));
            graphics.setColor(new Color(37,47,40));
            for(int i=0;i<shots.size();i++) {
                int x=16+i%columns*stride,y=16+i/columns*row;
                var shot=shots.get(i);
                graphics.drawImage(shot.pixels(),x,y,width,height,null);
                graphics.drawString(shot.label(),x,y+height+18);
            }
        } finally {graphics.dispose();}
        assertTrue(ImageIO.write(contact,"jpg",path.toFile()));
    }
}
