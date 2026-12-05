package com.invitemagic.cinematic;

import com.invitemagic.event.ceremony.CeremonyType;
import com.invitemagic.storage.AssetStorageProperties;
import com.invitemagic.storage.LocalAssetStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class VideoRealEncoderTests {
    @TempDir Path temporary;

    @Test void pansAndZoomsWithoutWholePixelJumps() throws Exception {
        String encoder=System.getenv("INVITEMAGIC_VIDEO_TEST_FFMPEG"),probe=System.getenv("INVITEMAGIC_VIDEO_TEST_FFPROBE");
        boolean configured=encoder!=null && probe!=null;
        if(Boolean.getBoolean("video.requireEncoder")) assertTrue(configured,"Real FFmpeg test prerequisites are required");
        assumeTrue(configured,"Set the FFmpeg and FFprobe acceptance tool paths");
        var media=new MediaProcessRunner();
        var limits=new VideoProperties(true,encoder,probe,180,104857600L,1073741824L,2,20,2,900,3,60,15);
        var tools=new VideoTools(limits,media);
        assertTrue(tools.available());

        var image=new BufferedImage(1080,1920,BufferedImage.TYPE_INT_RGB);
        var graphics=image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(506,0,8,image.getHeight());
        } finally {
            graphics.dispose();
        }
        assertTrue(ImageIO.write(image,"png",temporary.resolve(FfmpegCommands.frameFile(0)).toFile()));
        long deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(2);
        Runnable guard=()->assertTrue(System.nanoTime()<deadline,"Motion sample deadline exceeded");
        for(var motion:List.of(CinematicTemplate.Motion.SLOW_PAN,CinematicTemplate.Motion.SLOW_ZOOM_IN)) {
            var scene=new VideoSnapshot.Scene("motion",CinematicTemplate.SceneKind.CEREMONY,"synthetic","",5000,0,motion,Map.of());
            var snapshot=new VideoSnapshot(VideoSnapshot.SCHEMA,VideoSnapshot.ENGINE,"ROYAL_PALACE_01",1,"",Map.of(),
                    "en",VideoSnapshot.PROFILE,null,null,5000,List.of(scene),List.of());
            var timeline=VideoTimeline.of(snapshot,180);
            var segment=timeline.segments().getFirst();
            int part=motion.ordinal();
            assertEquals(0,media.run(tools.encoder(),FfmpegCommands.segment(snapshot,segment,part,2),temporary,guard,null).exit());

            String stripe="stripe-"+part+".gray";
            var decode=List.of("-v","error","-xerror","-nostdin","-protocol_whitelist","file,pipe","-threads","2",
                    "-i",FfmpegCommands.partFile(part),"-vf","crop=128:2:476:960,format=gray","-threads","1","-f","rawvideo",stripe);
            assertEquals(0,media.run(tools.encoder(),decode,temporary,guard,null).exit());
            byte[] pixels=Files.readAllBytes(temporary.resolve(stripe));
            int bytesPerFrame=128*2;
            assertEquals(timeline.frames()*bytesPerFrame,pixels.length);
            double first=stripeCenter(pixels,0),previous=first,maxStep=0;
            for(int offset=bytesPerFrame;offset<pixels.length;offset+=bytesPerFrame) {
                double center=stripeCenter(pixels,offset);
                maxStep=Math.max(maxStep,Math.abs(center-previous));
                previous=center;
            }
            double travel=first-previous;
            System.out.printf(java.util.Locale.ROOT,"VIDEO_MOTION motion=%s max_step_px=%.3f travel_px=%.3f%n",motion,maxStep,travel);
            assertTrue(maxStep<0.9,motion+" should move by less than one pixel between frames");
            double expected=motion==CinematicTemplate.Motion.SLOW_PAN?18.5:1;
            double tolerance=motion==CinematicTemplate.Motion.SLOW_PAN?2:0.6;
            assertEquals(expected,travel,tolerance,"Preserve the intended "+motion+" distance");
        }
    }

    private static double stripeCenter(byte[] pixels,int offset) {
        int sum=0,weighted=0;
        for(int x=0;x<128;x++) {
            int brightness=Math.max(0,Byte.toUnsignedInt(pixels[offset+x])-64);
            sum+=brightness;
            weighted+=brightness*x;
        }
        assertTrue(sum>0,"Expected a visible stripe");
        return (double)weighted/sum;
    }

    @Test void realProcessStopsOnCancellationAndTimeoutAndRejectsCorruptOutput() throws Exception {
        String encoder=System.getenv("INVITEMAGIC_VIDEO_TEST_FFMPEG"),probe=System.getenv("INVITEMAGIC_VIDEO_TEST_FFPROBE");
        boolean configured=encoder!=null && probe!=null;
        if(Boolean.getBoolean("video.requireEncoder")) assertTrue(configured,"Real FFmpeg test prerequisites are required");
        assumeTrue(configured,"Set the FFmpeg and FFprobe acceptance tool paths");
        var media=new MediaProcessRunner();
        var limits=new VideoProperties(true,encoder,probe,180,104857600L,1073741824L,2,20,2,30,3,60,15);
        var tools=new VideoTools(limits,media);
        assertTrue(tools.available());
        var arguments=List.of("-v","error","-nostdin","-re","-f","lavfi","-i","color=s=16x16:r=30","-t","20","-f","null","-");
        for(boolean cancel:List.of(true,false)) {
            long start=System.nanoTime(),deadline=start+TimeUnit.MILLISECONDS.toNanos(350);
            var stopped=assertThrows(RuntimeException.class,()->media.run(tools.encoder(),arguments,temporary,()->{
                if(System.nanoTime()>deadline) {
                    if(cancel) throw new VideoStopped();
                    throw VideoFailure.retry(VideoDtos.Failure.ATTEMPT_EXPIRED);
                }
            },null));
            if(cancel) assertInstanceOf(VideoStopped.class,stopped);
            else assertEquals(VideoDtos.Failure.ATTEMPT_EXPIRED,assertInstanceOf(VideoFailure.class,stopped).code);
            assertTrue(System.nanoTime()-start<TimeUnit.SECONDS.toNanos(7));
        }
        Files.write(temporary.resolve(VideoDisk.OUTPUT),new byte[4096]);
        var verifier=new VideoVerifier(media,tools,limits,JsonMapper.builder().build());
        assertEquals(VideoDtos.Failure.INVALID_VIDEO,
                assertThrows(VideoFailure.class,()->verifier.verify(temporary,new VideoTimeline(List.of(),30),false,()->{})).code);
    }

    @Test void encodesAndDecodesPortraitSilentEnglishAndHindiWithMusic() throws Exception {
        String encoder=System.getenv("INVITEMAGIC_VIDEO_TEST_FFMPEG"),probe=System.getenv("INVITEMAGIC_VIDEO_TEST_FFPROBE");
        boolean configured=encoder!=null && probe!=null;
        if(Boolean.getBoolean("video.requireEncoder")) assertTrue(configured,"Real FFmpeg test prerequisites are required");
        assumeTrue(configured,"Set INVITEMAGIC_VIDEO_TEST_FFMPEG and INVITEMAGIC_VIDEO_TEST_FFPROBE to run real encodes");

        var media=new MediaProcessRunner();
        var limits=new VideoProperties(true,encoder,probe,180,104857600L,1073741824L,2,20,2,900,3,60,15);
        var tools=new VideoTools(limits,media);
        assertTrue(tools.available(),"Approved FFmpeg and FFprobe must pass readiness");
        var metrics=new SimpleMeterRegistry();
        var assets=new LocalAssetStore(new AssetStorageProperties("local",temporary.toString(),temporary.toString(),
                temporary.toString(),true,true,20_971_520,10_000_000,0,0,100,5000,5,false,false),metrics);
        var disk=new VideoDisk(assets,limits,metrics);
        var registry=new CinematicTemplateRegistry();
        var template=registry.find("ROYAL_PALACE_01",1);
        var music=new VideoMusic();
        var resolver=new SceneResolver();
        var plans=new VideoPlans(registry,null,resolver,music);
        var json=JsonMapper.builder().build();
        var verifier=new VideoVerifier(media,tools,limits,json);
        var renderer=new VideoFrameEncoder(plans,limits,music,new SceneRenderer(),tools,disk,media,verifier);
        long deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(8);
        var control=new VideoEncoder.Control() {
            @Override public void check() { if(System.nanoTime()>deadline) throw new AssertionError("Encoder acceptance deadline exceeded"); }
            @Override public void update(VideoDtos.Phase phase,int progress) { check(); }
        };
        String sampleRoot=System.getProperty("video.sample.dir");
        Path samples=sampleRoot==null?null:Files.createDirectories(Path.of(sampleRoot));
        for(String locale : List.of("en","hi")) {
            boolean hindi="hi".equals(locale);
            var ceremony=new WeddingRenderSnapshot.Ceremony(1,CeremonyType.HALDI,hindi?"आँगन की हल्दी":"Garden Haldi",
                    LocalDate.of(2099,2,14),"17:00","18:30",hindi?"सूर्य महल":"Surya Palace",null);
            var synthetic=new WeddingRenderSnapshot("ROYAL_PALACE_01",1,locale,hindi?"अनाया":"Anaya",hindi?"कबीर":"Kabir",
                    LocalDate.of(2099,2,15),hindi?"सूर्य महल":"Surya Palace",hindi?"जयपुर":"Jaipur",List.of(ceremony),
                    hindi?"#साथसाथ":"#AnayaAndKabir",null,"synthetic");
            var source=plans.freeze(template,resolver.resolve(template.template(),synthetic),locale,hindi?"PALACE_DUSK_V1":null,180);
            var key=UUID.randomUUID().toString();
            var directory=disk.createAttempt(key);
            long started=System.nanoTime();
            var result=renderer.encode(source,directory,control);
            long wall=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started);
            assertEquals(VideoTimeline.of(source,180).frames(),result.frameCount());
            assertEquals(hindi?"aac":null,result.audioCodec());
            var decoded=media.run(tools.encoder(),List.of("-v","error","-xerror","-nostdin","-protocol_whitelist","file,pipe",
                    "-threads","2","-i",VideoDisk.OUTPUT,"-map","0:v:0","-map","0:a?","-f","null","-"),
                    directory,control::check,null);
            assertEquals(0,decoded.exit(),"Full video and audio decode");
            long work;
            try(var files=Files.list(directory)) {
                work=files.mapToLong(path->{try{return Files.size(path);}catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}}).sum();
            }
            System.out.printf(java.util.Locale.ROOT,"VIDEO_SAMPLE locale=%s frames=%d duration_ms=%d bytes=%d work_bytes=%d wall_ms=%d%n",
                    locale,result.frameCount(),result.durationMs(),result.byteCount(),work,wall);
            if(samples!=null) {
                Files.copy(directory.resolve(VideoDisk.OUTPUT),samples.resolve("royal-palace-"+locale+".mp4"),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                var inspection=media.run(tools.probe(),List.of("-v","error","-protocol_whitelist","file,pipe","-count_frames",
                        "-show_streams","-show_format","-of","json",VideoDisk.OUTPUT),directory,control::check,null);
                assertEquals(0,inspection.exit());
                var video=json.readTree(inspection.stdout()).path("streams").get(0);
                assertEquals(result.frameCount(),Integer.parseInt(video.path("nb_read_frames").asText()));
                Files.writeString(samples.resolve("royal-palace-"+locale+"-ffprobe.json"),inspection.stdout());
            }
            disk.publish(key,directory,result);
            try(var stored=disk.open(new VideoJobStore.StoredVideo(key,result))) { assertEquals(result.byteCount(),stored.size()); }
            disk.cleanup(key,false);
        }
    }
}
