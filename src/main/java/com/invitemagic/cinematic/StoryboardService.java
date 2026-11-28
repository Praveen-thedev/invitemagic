package com.invitemagic.cinematic;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
final class StoryboardService {
    private final CinematicTemplateRegistry templates;
    private final WeddingSnapshotReader snapshots;
    private final SceneResolver resolver;
    private final SceneRenderer renderer;

    StoryboardService(CinematicTemplateRegistry templates, WeddingSnapshotReader snapshots,
            SceneResolver resolver, SceneRenderer renderer) {
        this.templates = templates;
        this.snapshots = snapshots;
        this.resolver = resolver;
        this.renderer = renderer;
    }

    StoryboardDtos.Storyboard storyboard(long id, StoryboardDtos.Options options) {
        var template = templates.find(options.templateCode(),options.templateVersion());
        return resolver.resolve(template.template(),snapshots.read(id,options,template)).storyboard();
    }

    byte[] preview(long id, String sceneKey, StoryboardDtos.PreviewRequest request) {
        String expected = request.snapshotFingerprint();
        if (!expected.matches("[a-f0-9]{64}") || !sceneKey.matches("[a-z][a-z0-9-]{0,55}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid cinematic preview reference");
        }
        var options = request.options();
        var template = templates.find(options.templateCode(),options.templateVersion());
        var snapshot = snapshots.read(id,options,template);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                snapshot.sourceFingerprint().getBytes(StandardCharsets.US_ASCII))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Cinematic storyboard changed; reload before previewing");
        }
        var scene = resolver.resolve(template.template(),snapshot).scenes().stream()
                .filter(candidate -> candidate.manifest().sceneKey().equals(sceneKey)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"Cinematic scene not found"));
        return renderer.render(template,scene,snapshot.locale());
    }
}
