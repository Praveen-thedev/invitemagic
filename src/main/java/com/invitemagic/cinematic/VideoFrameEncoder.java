package com.invitemagic.cinematic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import com.invitemagic.personalization.CouplePhotos;
import com.invitemagic.personalization.Personalization.Art;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import static com.invitemagic.cinematic.VideoDtos.*;

@Component
final class VideoFrameEncoder implements VideoEncoder {
    private final VideoPlans plans;
    private final VideoProperties limits;
    private final VideoMusic music;
    private final SceneRenderer scenes;
    private final VideoTools tools;
    private final VideoDisk disk;
    private final MediaProcessRunner processes;
    private final VideoVerifier verifier;
    private final CouplePhotos photos;

    VideoFrameEncoder(VideoPlans plans,VideoProperties limits,VideoMusic music,SceneRenderer scenes,
            VideoTools tools,VideoDisk disk,MediaProcessRunner processes,VideoVerifier verifier) {
        this(plans,limits,music,scenes,tools,disk,processes,verifier,null);
    }

    @Autowired
    VideoFrameEncoder(VideoPlans plans,VideoProperties limits,VideoMusic music,SceneRenderer scenes,
            VideoTools tools,VideoDisk disk,MediaProcessRunner processes,VideoVerifier verifier,CouplePhotos photos) {
        this.plans=plans;this.limits=limits;this.music=music;this.scenes=scenes;this.tools=tools;this.disk=disk;
        this.processes=processes;this.verifier=verifier;
        this.photos=photos;
    }

    @Override public Metadata encode(VideoSnapshot snapshot,Path attempt,Control control) throws IOException {
        var template=plans.pinned(snapshot);
        Art art=null;
        if(snapshot.personalization()!=null) try { art=photos.art(snapshot.personalization()); }
        catch(ResponseStatusException e) { throw VideoFailure.permanent(Failure.SNAPSHOT_INVALID); }
        var timeline=VideoTimeline.of(snapshot,limits.maxSeconds());
        boolean audio=snapshot.musicCode()!=null;
        if(audio) music.write(snapshot,attempt.resolve("music.wav"));
        control.update(Phase.RENDERING,5);
        for(int index=0; index<snapshot.scenes().size(); index++) {
            var scene=snapshot.scenes().get(index);
            control.check();
            try {
                byte[] frame=scenes.renderVideo(template,scene,snapshot.locale(),art);
                Files.write(attempt.resolve(FfmpegCommands.frameFile(index)),frame,StandardOpenOption.CREATE_NEW);
            } catch(ResponseStatusException ex) {
                if(ex.getStatusCode().value()==400) throw VideoFailure.overflow(scene.key());
                if(ex.getStatusCode().value()==429) throw VideoFailure.retry(Failure.RESOURCE_LIMIT);
                throw VideoFailure.permanent(Failure.TEMPLATE_VERSION_UNAVAILABLE);
            }
            disk.checkBudget(attempt);
            control.update(Phase.RENDERING,5+30*(index+1)/snapshot.scenes().size());
        }
        // All HD frames must fit and render before the first encoder segment starts.
        control.update(Phase.ENCODING,35);
        int encoded=0;
        for(int index=0; index<timeline.segments().size(); index++) {
            var part=timeline.segments().get(index);
            var progress=new AtomicInteger();
            int preceding=encoded;
            int[] last={35+55*preceding/timeline.frames()};
            run(attempt,FfmpegCommands.segment(snapshot,part,index,limits.threads()),control,progress::set,()->{
                int current=35+55*(preceding+Math.min(part.length(),progress.get()))/timeline.frames();
                if(current>last[0]) { control.update(Phase.ENCODING,current);last[0]=current; }
            });
            encoded+=part.length();
            control.update(Phase.ENCODING,35+55*encoded/timeline.frames());
        }
        Files.writeString(attempt.resolve("timeline.ffconcat"),FfmpegCommands.concat(timeline),StandardOpenOption.CREATE_NEW);
        run(attempt,FfmpegCommands.mux(timeline,audio,limits.maxBytes()),control,frame->{},()->{});
        control.update(Phase.VERIFYING,93);
        return verifier.verify(attempt,timeline,audio,control::check);
    }

    private void run(Path attempt,java.util.List<String> args,Control control,IntConsumer frame,Runnable tick) throws IOException {
        control.check();
        long[] lastBudget={System.nanoTime()};
        var result=processes.run(tools.encoder(),args,attempt,()->{
            control.check();
            tick.run();
            if(System.nanoTime()-lastBudget[0]>1_000_000_000L) {
                disk.checkBudget(attempt);
                lastBudget[0]=System.nanoTime();
            }
        },frame);
        disk.checkBudget(attempt);
        control.check();
        if(result.exit()!=0) throw VideoFailure.retry(Failure.ENCODER_FAILED);
    }
}
