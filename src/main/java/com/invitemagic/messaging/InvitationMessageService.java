package com.invitemagic.messaging;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.invitation.Invitation;
import com.invitemagic.invitation.InvitationRepository;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static com.invitemagic.messaging.InvitationMessageDtos.*;

@Service
@Transactional(readOnly = true)
public class InvitationMessageService {
    private final CurrentCustomer customers;
    private final InvitationRepository invitations;
    private final InvitationMessageRepository messages;
    private final CaptionGenerator captions;

    InvitationMessageService(CurrentCustomer customers, InvitationRepository invitations,
            InvitationMessageRepository messages, CaptionGenerator captions) {
        this.customers = customers;
        this.invitations = invitations;
        this.messages = messages;
        this.captions = captions;
    }

    Preview preview(Long id, PreviewRequest request) {
        var event = owned(id).getEvent();
        return previewDraft(event.getBrideName(),event.getGroomName(),event.getWeddingDate(),
                event.getVenue(),event.getCity(),request);
    }

    public Preview previewDraft(String bride,String groom,java.time.LocalDate date,String venue,String city,PreviewRequest request) {
        var language = MessageLanguage.parse(request.language());
        var tone = MessageTone.parse(request.tone());
        String hashtag = MessageText.hashtag(request.hashtag());
        String story = MessageText.story(request.story());
        String caption = MessageText.caption(captions.generate(bride,groom,date,venue,city,
                language, tone, Boolean.TRUE.equals(request.includeEmojis()), story));
        return new Preview(caption, HashtagGenerator.suggest(bride,groom,language),
                language.code(), tone.name(), hashtag);
    }

    public static void validateStudioMessage(String language,String tone,String caption,String hashtag) {
        MessageLanguage.parse(language);
        MessageTone.parse(tone);
        if(caption!=null && !caption.isBlank()) MessageText.caption(caption);
        MessageText.hashtag(hashtag);
    }

    Suggestions suggest(Long id, SuggestionRequest request) {
        var event = owned(id).getEvent();
        var language = MessageLanguage.parse(request.language());
        return new Suggestions(HashtagGenerator.suggest(event.getBrideName(), event.getGroomName(), language));
    }

    Saved get(Long id, String code) {
        owned(id);
        var language = MessageLanguage.parse(code);
        return messages.findByInvitationIdAndLanguage(id, language.code()).map(InvitationMessage::response)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invitation message not found"));
    }

    public record StoryboardMessage(String hashtag, String caption, long version) {}

    /** Internal input for the private storyboard revision. */
    public StoryboardMessage storyboardMessage(long id, String code) {
        owned(id);
        var language = MessageLanguage.parse(code);
        return messages.findByInvitationIdAndLanguage(id, language.code())
                .map(InvitationMessage::response)
                .map(message -> new StoryboardMessage(message.hashtag(), message.caption(), message.version()))
                .orElseGet(() -> new StoryboardMessage(null, null, -1));
    }

    @Transactional
    public Saved save(Long id, String code, SaveRequest request) {
        // Serialize the narrow read/insert section even when no child row exists yet.
        Invitation invitation;
        try {
            invitation = invitations.findOwnedForUpdate(id, customers.customerId())
                    .orElseThrow(() -> customers.notFound(id));
        } catch (PessimisticLockingFailureException exception) {
            throw versionConflict();
        }
        var language = MessageLanguage.parse(code);
        var tone = MessageTone.parse(request.tone());
        String caption = MessageText.caption(request.caption());
        String hashtag = MessageText.hashtag(request.hashtag());
        var existing = messages.findByInvitationIdAndLanguage(id, language.code());

        if (existing.isEmpty()) {
            if (request.version() != null) throw versionConflict();
            return messages.saveAndFlush(new InvitationMessage(invitation, language, tone, caption, hashtag)).response();
        }
        var message = existing.get();
        if (request.version() == null || request.version() != message.version()) throw versionConflict();
        message.update(tone, caption, hashtag);
        messages.flush();
        return message.response();
    }

    private Invitation owned(Long id) {
        return invitations.findByIdAndEventCustomerId(id, customers.customerId())
                .orElseThrow(() -> customers.notFound(id));
    }

    private static ResponseStatusException versionConflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Invitation message changed; reload before saving");
    }
}
