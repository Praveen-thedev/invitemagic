package com.invitemagic.messaging;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import static com.invitemagic.messaging.InvitationMessageDtos.*;

@RestController
@RequestMapping("/api/v1/invitations/{id}")
class InvitationMessageController {
    private final InvitationMessageService service;

    InvitationMessageController(InvitationMessageService service) {
        this.service = service;
    }

    @PostMapping("/messages/preview")
    Preview preview(@PathVariable Long id, @RequestBody PreviewRequest request) {
        return service.preview(id, request);
    }

    @PostMapping("/hashtags/suggestions")
    Suggestions suggestions(@PathVariable Long id, @RequestBody SuggestionRequest request) {
        return service.suggest(id, request);
    }

    @GetMapping("/messages/{language}")
    Saved get(@PathVariable Long id, @PathVariable String language) {
        return service.get(id, language);
    }

    @PutMapping("/messages/{language}")
    Saved save(@PathVariable Long id, @PathVariable String language, @Valid @RequestBody SaveRequest request) {
        return service.save(id, language, request);
    }
}
