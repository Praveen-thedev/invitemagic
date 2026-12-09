package com.invitemagic.cinematic;

import com.invitemagic.personalization.Personalization;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
final class VideoPlans {
    private final CinematicTemplateRegistry registry;
    private final WeddingSnapshotReader reader;
    private final SceneResolver resolver;
    private final VideoMusic music;
    private final Map<String,String> fonts;

    VideoPlans(CinematicTemplateRegistry registry, WeddingSnapshotReader reader, SceneResolver resolver, VideoMusic music)
            throws IOException {
        this.registry=registry;
        this.reader=reader;
        this.resolver=resolver;
        this.music=music;
        var digests = new HashMap<String,String>();
        for(String name : List.of("NotoSansDevanagari-Regular.ttf","Lora-Variable.ttf")) {
            try(var input = new ClassPathResource("fonts/"+name).getInputStream()) {
                byte[] bytes=input.readNBytes(2*1024*1024+1);
                if(bytes.length<1 || bytes.length>2*1024*1024) throw new IOException("Invalid bundled video font");
                digests.put(name,VideoSnapshotCodec.digest(bytes));
            }
        }
        fonts=Map.copyOf(digests);
    }

    VideoSnapshot capture(long invitation, VideoDtos.Submit request, int maxSeconds) {
        return capture(invitation,request,maxSeconds,null);
    }

    VideoSnapshot capture(long invitation, VideoDtos.Submit request, int maxSeconds,Personalization.Design design) {
        var options=request.options();
        var template=registry.find(options.templateCode(),options.templateVersion());
        var source=reader.read(invitation,options,template);
        if (!MessageDigest.isEqual(source.sourceFingerprint().getBytes(StandardCharsets.US_ASCII),
                request.snapshotFingerprint().getBytes(StandardCharsets.US_ASCII))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Cinematic storyboard changed; reload before previewing");
        }
        return freeze(template,resolver.resolve(template.template(),source),source.locale(),request.musicCode(),maxSeconds,design);
    }

    VideoSnapshot freeze(CinematicTemplateRegistry.Registered template,SceneResolver.Plan plan,String locale,
            String musicCode,int maxSeconds) {
        return freeze(template,plan,locale,musicCode,maxSeconds,null);
    }

    VideoSnapshot freeze(CinematicTemplateRegistry.Registered template,SceneResolver.Plan plan,String locale,
            String musicCode,int maxSeconds,Personalization.Design design) {
        Personalization.validatePinned(design,template.template().templateCode(),template.template().templateVersion());
        var scenes=plan.scenes().stream().map(scene->new VideoSnapshot.Scene(scene.manifest().sceneKey(),
                scene.manifest().kind(),scene.layoutAssetId(),VideoSnapshotCodec.digest(template.artwork(scene.layoutAssetId())),
                scene.manifest().durationMs(),scene.manifest().transitionOut().durationMs(),
                scene.manifest().motion(),scene.text())).toList();
        var snapshot=new VideoSnapshot(design==null?VideoSnapshot.SCHEMA:VideoSnapshot.PERSONALIZED_SCHEMA,VideoSnapshot.ENGINE,template.template().templateCode(),
                template.template().templateVersion(),template.digest(),fonts,locale,VideoSnapshot.PROFILE,
                musicCode,music.select(musicCode),plan.storyboard().totalDurationMs(),scenes,plan.storyboard().warnings(),design);
        try { VideoTimeline.of(snapshot,maxSeconds); }
        catch(VideoFailure e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Video storyboard exceeds render limits"); }
        return snapshot;
    }

    CinematicTemplateRegistry.Registered pinned(VideoSnapshot source) {
        try {
            int schema=source.personalization()==null?VideoSnapshot.SCHEMA:VideoSnapshot.PERSONALIZED_SCHEMA;
            if(source.schemaVersion()!=schema || !VideoSnapshot.ENGINE.equals(source.engineRevision())
                    || !VideoSnapshot.PROFILE.equals(source.profile()) || !fonts.equals(source.fontDigests())) throw unavailable();
            var template=registry.find(source.templateCode(),source.templateVersion());
            if(!template.digest().equals(source.templateDigest())) throw unavailable();
            Personalization.validatePinned(source.personalization(),source.templateCode(),source.templateVersion());
            for(var scene : source.scenes()) {
                if(!VideoSnapshotCodec.digest(template.artwork(scene.asset())).equals(scene.assetDigest())) throw unavailable();
            }
            return template;
        } catch (ResponseStatusException | NullPointerException e) {
            throw unavailable();
        }
    }

    private static VideoFailure unavailable() {
        return VideoFailure.permanent(VideoDtos.Failure.TEMPLATE_VERSION_UNAVAILABLE);
    }
}
