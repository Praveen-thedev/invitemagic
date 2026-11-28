package com.invitemagic.cinematic;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class CinematicController {
    private final CinematicTemplateRegistry templates;
    private final StoryboardService storyboards;

    CinematicController(CinematicTemplateRegistry templates, StoryboardService storyboards) {
        this.templates = templates;
        this.storyboards = storyboards;
    }

    @GetMapping("/cinematic/templates")
    List<StoryboardDtos.TemplateSummary> templates() {
        return templates.catalog();
    }

    @PostMapping(path = "/invitations/{id}/cinematic/storyboard", consumes = MediaType.APPLICATION_JSON_VALUE)
    StoryboardDtos.Storyboard storyboard(@PathVariable long id, @Valid @RequestBody StoryboardDtos.Options options) {
        return storyboards.storyboard(id,options);
    }

    @PostMapping(path = "/invitations/{id}/cinematic/scenes/{sceneKey}/preview", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<byte[]> preview(@PathVariable long id, @PathVariable String sceneKey,
            @Valid @RequestBody StoryboardDtos.PreviewRequest request) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                .header(HttpHeaders.CACHE_CONTROL,"private, no-store")
                .header("X-Content-Type-Options","nosniff")
                .header("Referrer-Policy","no-referrer")
                .body(storyboards.preview(id,sceneKey,request));
    }
}
