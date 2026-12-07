package com.invitemagic.template;

import com.invitemagic.template.dto.TemplateResponse;
import com.invitemagic.rendering.CardLanguage;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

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
            @PathVariable String templateCode, @RequestParam(required = false) String language,
            @RequestParam(required = false) String size) {
        CardLanguage cardLanguage;
        try {
            cardLanguage = CardLanguage.from(language);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported invitation language");
        }

        if(size!=null&&!"thumbnail".equals(size)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported preview size");
        byte[] image = size!=null ? previewService.collectionThumbnail(templateCode,cardLanguage)
                : cardLanguage == CardLanguage.EN ? previewService.generatePreview(templateCode)
                : previewService.generatePreview(templateCode, cardLanguage);

        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(
                        CacheControl.noStore()
                )
                .body(image);
    }
}
