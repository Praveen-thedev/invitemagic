package com.invitemagic.template;

import com.invitemagic.template.dto.TemplateResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.List;

@RestController
@RequestMapping("/api/v1/templates")
public class TemplateController {

    private final TemplateService templateService;
    private final TemplatePreviewService previewService;

    public TemplateController(TemplateService templateService, TemplatePreviewService previewService) {
        this.templateService = templateService;
        this.previewService = previewService;
    }

    @GetMapping
    public List<TemplateResponse> getActiveTemplates() {
        return templateService.getActiveTemplates();
    }
    @GetMapping(
            value = "/{templateCode}/preview",
            produces = MediaType.IMAGE_PNG_VALUE
    )
    public ResponseEntity<byte[]> preview(
            @PathVariable String templateCode) throws Exception {

        byte[] image = previewService.generatePreview(templateCode);

        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(
                        CacheControl.maxAge(
                                Duration.ofHours(1)
                        ).cachePublic()
                )
                .body(image);
    }
}