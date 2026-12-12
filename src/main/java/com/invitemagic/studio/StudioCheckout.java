package com.invitemagic.studio;

import com.invitemagic.billing.BillingService;
import com.invitemagic.billing.ProjectAccess;
import com.invitemagic.cinematic.StudioCinema;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import static com.invitemagic.studio.StudioDraftStore.problem;

@Service
public class StudioCheckout {
    private final StudioDraftStore drafts;
    private final StudioPreview previews;
    private final StudioCinema cinema;
    private final BillingService billing;

    StudioCheckout(StudioDraftStore drafts,StudioPreview previews,StudioCinema cinema,BillingService billing) {
        this.drafts=drafts;
        this.previews=previews;
        this.cinema=cinema;
        this.billing=billing;
    }

    public BillingService.Receipt start(UUID draft,UUID key,String code,int version,long revision,String fingerprint) {
        var row=StudioDraftStore.editable(drafts.read(draft,false),revision);
        if(!fingerprint.equals(row.view().fingerprint())) throw StudioDraftStore.stale();
        var checked=previews.prepare(row);
        if(!fingerprint.equals(checked.fingerprint())) throw StudioDraftStore.stale();
        var payload=row.view().payload();
        if((payload.video() || "PREMIUM".equals(code) || "ROYAL".equals(code)) && !cinema.available())
            throw problem(HttpStatus.SERVICE_UNAVAILABLE,"Cinematic video renderer is unavailable");
        return billing.start(draft,key,code,version,revision,fingerprint,
                ProjectAccess.requirements(payload.cardTemplate(),payload.video(),checked.style()!=null));
    }
}

