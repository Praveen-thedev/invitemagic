package com.invitemagic.studio;

import com.invitemagic.cinematic.StudioCinema;
import com.invitemagic.event.ceremony.CeremonyDtos;
import com.invitemagic.event.ceremony.CeremonyService;
import com.invitemagic.invitation.generation.GenerationRequest;
import com.invitemagic.messaging.InvitationMessageDtos.PreviewRequest;
import com.invitemagic.messaging.InvitationMessageService;
import com.invitemagic.messaging.MessageText;
import com.invitemagic.template.TemplatePreviewService;
import com.invitemagic.validation.PlainText;
import com.invitemagic.personalization.CouplePhotos;
import com.invitemagic.personalization.Personalization;
import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import static com.invitemagic.studio.StudioDraft.*;
import static com.invitemagic.studio.StudioDraftStore.*;

@Service
class StudioPreview {
    record Reviewed(long revision,String fingerprint,String caption,List<String> hashtags,Object storyboard,boolean rendererAvailable) {}
    record Caption(String caption,List<String> hashtags) {}
    record Prepared(GenerationRequest card,List<CeremonyDtos.Item> events,String caption,List<String> suggestions,
                    String hashtag,StudioCinema.Design cinema,String fingerprint,Personalization.Design style) {}

    private final StudioDraftStore drafts;
    private final InvitationMessageService messages;
    private final StudioCinema cinema;
    private final TemplatePreviewService cards;
    private final Validator validator;
    private final CouplePhotos photos;

    StudioPreview(StudioDraftStore drafts,InvitationMessageService messages,StudioCinema cinema,
            TemplatePreviewService cards,Validator validator,CouplePhotos photos) {
        this.drafts=drafts; this.messages=messages; this.cinema=cinema; this.cards=cards; this.validator=validator; this.photos=photos;
    }

    void validateEditable(Payload payload) {
        if(payload.format()==Format.VIDEO) throw problem(HttpStatus.BAD_REQUEST,"Standalone video is unavailable");
        var ids=new HashSet<UUID>();
        for(var event:payload.events()) {
            if(!ids.add(event.id())) throw problem(HttpStatus.BAD_REQUEST,"Draft ceremony IDs must be distinct");
            if(event.title()!=null && !event.title().isBlank() && event.date()!=null)
                CeremonyService.validateStudioEvent(event.write(0));
        }
        InvitationMessageService.validateStudioMessage(payload.captionLanguage(),payload.tone(),payload.caption(),
                optional(payload.hashtag(),80));
        optional(payload.closing(),150);
        Personalization.normalize(payload.personalization(),payload.cardTemplate(),payload.videoTemplate(),payload.videoVersion(),payload.video());
    }

    Reviewed review(UUID id,long revision) {
        var row=editable(drafts.read(id,false),revision);
        var prepared=prepare(row);
        cards.privatePreview(prepared.card(),photos.art(prepared.style()));
        Object storyboard=prepared.cinema()==null?null:cinema.preflight(prepared.card(),prepared.events(),
                prepared.cinema(),prepared.fingerprint());
        drafts.review(id,revision,prepared.fingerprint());
        return new Reviewed(revision,prepared.fingerprint(),prepared.caption(),prepared.suggestions(),storyboard,cinema.available());
    }

    Caption caption(UUID id,long revision) {
        var value=prepare(editable(drafts.read(id,false),revision));
        return new Caption(value.caption(),value.suggestions());
    }

    byte[] image(UUID id, String scene, String fingerprint) {
        var row=drafts.read(id,false);
        if(!fingerprint.equals(row.view().fingerprint())) throw stale();
        var value=prepare(row);
        if(!fingerprint.equals(value.fingerprint())) throw stale();
        var art=photos.art(value.style());
        if(scene==null) return cards.privatePreview(value.card(),art);
        if(value.cinema()==null) throw problem(HttpStatus.NOT_FOUND,"Cinematic scene not found");
        return cinema.still(value.card(),value.events(),value.cinema(),fingerprint,scene,art);
    }

    Prepared prepare(Row row) {
        Payload value=row.view().payload();
        if(value.format()==Format.VIDEO) throw problem(HttpStatus.BAD_REQUEST,"Standalone video is unavailable");
        var violations=validator.validate(value.card());
        if(!violations.isEmpty()) throw problem(HttpStatus.BAD_REQUEST,"Complete the card template and wedding details");
        var settings=Personalization.normalize(value.personalization(),value.cardTemplate(),value.videoTemplate(),value.videoVersion(),value.video());
        var style=Personalization.resolve(value.cardTemplate(),settings,
                settings==null || settings.photo()==null?null:photos.pin(row.view().id(),settings.photo()));
        var card=GenerationRequest.of(value.card(),style);
        var events=value.events().stream().map(event->CeremonyService.validateStudioEvent(event.write(0))).toList();
        String hashtag=MessageText.hashtag(optional(value.hashtag(),80));
        var generated=messages.previewDraft(card.bride(),card.groom(),card.date(),card.venue(),card.city(),
                new PreviewRequest(value.captionLanguage(),value.tone(),false,hashtag,null));
        String caption=optional(value.caption(),3000);
        StudioCinema.Design design=null;
        String revision=cards.studioRevision(value.cardTemplate());
        if(value.video()) {
            if(value.videoTemplate()==null || value.videoVersion()==null)
                throw problem(HttpStatus.BAD_REQUEST,"Select a cinematic template");
            design=new StudioCinema.Design(value.videoTemplate(),value.videoVersion(),value.sceneLanguage(),
                    value.captionLanguage(),value.includeHashtag()?hashtag:null,optional(value.closing(),150),value.music(),style);
            revision+=":"+cinema.revision(design);
        }
        if(style!=null) revision+=":"+Personalization.fingerprint(style);
        return new Prepared(card,events,caption==null?generated.caption():caption,generated.hashtagSuggestions(),
                hashtag,design,digest(row.view().id()+":"+row.view().revision()+":"+revision+":"+row.payload()),style);
    }

    private static String optional(String source,int max) {
        if(source==null) return null;
        String text=PlainText.trim(PlainText.normalize(source.replace("\r\n","\n").replace('\r','\n')));
        if(PlainText.hasUnsupportedControl(text) || text.codePointCount(0,text.length())>max)
            throw problem(HttpStatus.BAD_REQUEST,"Draft text exceeds its character limit or contains invalid characters");
        return text.isEmpty()?null:text;
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
