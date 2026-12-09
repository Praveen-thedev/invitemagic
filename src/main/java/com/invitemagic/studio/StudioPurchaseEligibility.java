package com.invitemagic.studio;

import com.invitemagic.billing.BillingSettings.Feature;
import com.invitemagic.billing.ProjectEntitlements;
import com.invitemagic.cinematic.StudioCinema;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class StudioPurchaseEligibility {
    private final StudioDraftStore drafts;
    private final StudioPreview previews;
    private final StudioCinema cinema;

    StudioPurchaseEligibility(StudioDraftStore drafts, StudioPreview previews, StudioCinema cinema) {
        this.drafts = drafts;
        this.previews = previews;
        this.cinema = cinema;
    }

    public boolean videoAvailable() { return cinema.available(); }

    public Set<Feature> check(UUID draft, long revision) {
        var row = StudioDraftStore.editable(drafts.read(draft, false), revision);
        var prepared = previews.prepare(row);
        if (!prepared.fingerprint().equals(row.view().fingerprint()))
            throw StudioDraftStore.problem(HttpStatus.CONFLICT, "Review the current draft before checkout");
        if (row.view().payload().video() && !cinema.available())
            throw StudioDraftStore.problem(HttpStatus.SERVICE_UNAVAILABLE, "Cinematic video renderer is unavailable");
        var payload = row.view().payload();
        return ProjectEntitlements.required(payload.cardTemplate(), payload.video(), payload.personalization() != null);
    }
}
