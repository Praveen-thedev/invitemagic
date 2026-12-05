package com.invitemagic.cinematic;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static com.invitemagic.cinematic.CinematicTemplate.*;
import static com.invitemagic.cinematic.VideoDtos.*;
import static org.junit.jupiter.api.Assertions.*;

class VideoEngineTests {
    @Test void frameMathPreservesCutsAndQuantizesCrossfadesOnce() {
        var plan=VideoTimeline.of(snapshot(List.of(scene(0,1050,2),scene(1,992,0),scene(2,1600,516),scene(3,1225,0))),180);
        assertEquals(32+30+48+37-1-15,plan.frames());
        assertEquals(List.of(31,1,29,33,15,22),plan.segments().stream().map(VideoTimeline.Segment::length).toList());
        assertEquals(31,plan.segments().get(1).from());
        assertTrue(plan.segments().get(1).transition());
        assertFalse(plan.segments().getLast().transition());
        assertTrue(FfmpegCommands.concat(plan).startsWith("ffconcat version 1.0\nfile 'part-000.mp4'\n"));
        assertThrows(VideoFailure.class,()->VideoTimeline.of(snapshot(List.of(scene(0,500,500),scene(1,1000,0))),180));
        assertThrows(VideoFailure.class,()->VideoTimeline.of(snapshot(List.of(scene(0,500,2))),180));
    }

    @Test void honorsTheMaximumSceneProfileWithoutUsingTextInCommands() {
        var rows=IntStream.range(0,34).mapToObj(i->scene(i,5000,i==33?0:417)).toList();
        var snapshot=snapshot(rows);
        var plan=VideoTimeline.of(snapshot,180);
        assertEquals(5100-33*13,plan.frames());
        assertEquals(67,plan.segments().size());
        assertThrows(VideoFailure.class,()->VideoTimeline.of(snapshot,20));
        var args=FfmpegCommands.segment(snapshot,plan.segments().get(1),1,2);
        assertTrue(args.contains("file,pipe"));
        assertTrue(args.contains("-nostdin"));
        assertTrue(args.contains("frame-000.png"));
        assertTrue(args.contains("frame-001.png"));
        assertTrue(args.contains("part-001.mp4"));
        assertFalse(String.join(" ",args).contains("name ; not a filter"));
        assertFalse(FfmpegCommands.mux(plan,true,104857600).contains("-shortest"));
    }

    @Test void snapshotEncodingAndIdempotencyAreCanonicalAndAuthenticatedContentIsBounded() {
        var codec=new VideoSnapshotCodec();
        var original=snapshot(List.of(scene(1,4000,0)));
        var encoded=codec.encode(original);
        assertEquals(original,codec.decode(encoded.payload(),encoded.digest()));
        assertEquals(encoded,codec.encode(codec.decode(encoded.payload(),encoded.digest())));
        assertThrows(VideoFailure.class,()->codec.decode(encoded.payload()+" ","0".repeat(64)));
        String demo="a".repeat(64);
        var first=new Submit(new StoryboardDtos.Options("ROYAL_PALACE_01",1,"hi",List.of(12L,1L),true,null," वर "," Palace "),demo,null);
        var second=new Submit(new StoryboardDtos.Options("ROYAL_PALACE_01",1,"hi",List.of(1L,12L),true,"hi","#वर","Palace"),demo,null);
        assertEquals(codec.requestHash(codec.normalize(first)),codec.requestHash(codec.normalize(second)));
        assertEquals(new VideoContent.Range(7,9),VideoContent.parse("bytes=-3",10));
        assertEquals(new VideoContent.Range(3,9),VideoContent.parse("bytes=3-",10));
        assertEquals(new VideoContent.Range(0,9),VideoContent.parse("bytes=0-30",10));
        assertNull(VideoContent.parse("bytes=0-1,2-3",10));
        assertNull(VideoContent.parse("bytes=9-2",10));
        assertNull(VideoContent.parse("bytes=20-30",10));
        assertNull(VideoContent.parse("bytes=-9223372036854775808",10));
    }

    @Test void unavailableBinaryAndInvalidProbeFailClosed() {
        var properties=new VideoProperties(true,"relative","relative",180,104857600,1073741824L,2,20,2,900,3,60,15);
        var runner=new MediaProcessRunner();
        var tools=new VideoTools(properties,runner);
        assertFalse(tools.available());
        var check=new VideoVerifier(runner,tools,properties,JsonMapper.builder().build());
        var plan=VideoTimeline.of(snapshot(List.of(scene(1,4000,0))),180);
        for(String invalid:List.of("{}", "{\"streams\":[{\"codec_type\":\"video\",\"codec_name\":\"h264\",\"width\":1}]}","broken")) {
            assertEquals(Failure.INVALID_VIDEO,assertThrows(VideoFailure.class,()->check.validate(invalid,plan,false,1024)).code);
        }
    }

    private static VideoSnapshot.Scene scene(int key,int duration,int overlap) {
        return new VideoSnapshot.Scene("ceremony-"+key,SceneKind.CEREMONY,"ceremony","f".repeat(64),duration,overlap,
                Motion.SLOW_ZOOM_IN,Map.of(Slot.TITLE,"name ; not a filter"));
    }

    private static VideoSnapshot snapshot(List<VideoSnapshot.Scene> scenes) {
        return new VideoSnapshot(1,VideoSnapshot.ENGINE,"ROYAL_PALACE_01",1,"a".repeat(64),Map.of("Lora","b".repeat(64)),
                "en",VideoSnapshot.PROFILE,null,null,1000,scenes,List.of());
    }
}
