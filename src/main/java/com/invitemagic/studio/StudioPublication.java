package com.invitemagic.studio;

import com.invitemagic.cinematic.StudioCinema;
import com.invitemagic.event.ceremony.CeremonyService;
import com.invitemagic.messaging.InvitationMessageDtos.SaveRequest;
import com.invitemagic.messaging.InvitationMessageService;
import java.util.LinkedHashMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import static com.invitemagic.studio.StudioDraft.*;

@Service
class StudioPublication {
    private final StudioDraftStore drafts;
    private final CeremonyService ceremonies;
    private final InvitationMessageService messages;
    private final StudioCinema cinema;

    StudioPublication(StudioDraftStore drafts,CeremonyService ceremonies,InvitationMessageService messages,StudioCinema cinema) {
        this.drafts=drafts; this.ceremonies=ceremonies; this.messages=messages; this.cinema=cinema;
    }

    @Transactional
    void attach(UUID id,long invitation,StudioPreview.Prepared prepared) {
        var draft=drafts.read(id,true).view();
        if(draft.invitationId()!=null) return;
        if(draft.status()!=State.SUBMITTING) throw StudioDraftStore.stale();
        var payload=draft.payload();
        var schedule=ceremonies.installStudioSchedule(invitation,payload.events().stream().map(event->event.write(0)).toList());
        messages.save(invitation,payload.captionLanguage(),
                new SaveRequest(payload.tone(),prepared.caption(),prepared.hashtag(),null));
        var mapping=new LinkedHashMap<UUID,Long>();
        for(int i=0;i<payload.events().size();i++) mapping.put(payload.events().get(i).id(),schedule.ceremonies().get(i).id());
        drafts.attach(id,invitation,mapping);
    }

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    View finish(UUID id,StudioPreview.Prepared prepared) {
        var draft=drafts.read(id,true).view();
        if(draft.status()==State.SUBMITTED) return draft;
        if(draft.status()!=State.SUBMITTING || draft.invitationId()==null) throw StudioDraftStore.stale();
        String job=prepared.cinema()==null?null:cinema.enqueue(draft.invitationId(),"studio-"+id,
                prepared.cinema(),prepared.card(),prepared.events());
        drafts.finish(id,job);
        return drafts.read(id,false).view();
    }
}
