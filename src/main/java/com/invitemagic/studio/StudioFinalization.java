package com.invitemagic.studio;

import com.invitemagic.cinematic.StudioCinema;
import com.invitemagic.invitation.generation.InvitationGenerationService;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import static com.invitemagic.studio.StudioDraft.*;
import static com.invitemagic.studio.StudioDraftStore.*;

@Service
class StudioFinalization {
    private final StudioDraftStore drafts;
    private final StudioPreview preview;
    private final StudioCinema cinema;
    private final InvitationGenerationService generation;
    private final StudioPublication publication;
    private final com.invitemagic.personalization.CouplePhotos photos;
    private final com.invitemagic.billing.ProjectAccess access;

    StudioFinalization(StudioDraftStore drafts,StudioPreview preview,StudioCinema cinema,
            InvitationGenerationService generation,StudioPublication publication,com.invitemagic.personalization.CouplePhotos photos,
            com.invitemagic.billing.ProjectAccess access) {
        this.drafts=drafts; this.preview=preview; this.cinema=cinema; this.generation=generation; this.publication=publication;
        this.photos=photos;
        this.access=access;
    }

    View submit(UUID id,Submit request,UUID key) {
        var row=drafts.read(id,false);
        if(row.view().status()==State.DRAFT) {
            var prepared=confirmed(row,request.fingerprint());
            var payload=row.view().payload();
            access.requireDraft(id,com.invitemagic.billing.ProjectAccess.requirements(payload.cardTemplate(),payload.video(),prepared.style()!=null));
            if(row.view().payload().video() && !cinema.available())
                throw problem(HttpStatus.SERVICE_UNAVAILABLE,"Cinematic video renderer is unavailable");
        }
        var accepted=drafts.accept(id,request,key);
        return accepted.status()==State.SUBMITTED?accepted:resume(id);
    }

    View resume(UUID id) {
        var row=drafts.read(id,false);
        var draft=row.view();
        if(draft.status()==State.SUBMITTED) return draft;
        if(draft.status()!=State.SUBMITTING) throw stale();
        var confirmed=confirmed(row,draft.fingerprint());
        if(draft.invitationId()==null) {
            String generationKey=UUID.nameUUIDFromBytes(("studio:card:v1:"+id).getBytes(StandardCharsets.UTF_8)).toString();
            var card=generation.createStudio(draft.payload().card(),generationKey,photos.art(confirmed.style()),id);
            if(!"GENERATED".equals(card.status())) return drafts.read(id,false).view();
            publication.attach(id,card.invitationId(),confirmed);
        }
        return publication.finish(id,confirmed);
    }

    private StudioPreview.Prepared confirmed(Row row,String fingerprint) {
        if(!fingerprint.equals(row.view().fingerprint())) throw stale();
        var current=preview.prepare(row);
        if(!current.fingerprint().equals(fingerprint)) throw stale();
        return current;
    }
}
