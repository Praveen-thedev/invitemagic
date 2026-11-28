package com.invitemagic.cinematic;

import com.invitemagic.event.ceremony.CeremonyType;
import java.time.LocalDate;
import java.util.List;

/** Detached, minimal input for scene resolution. The render path never receives a JPA entity. */
record WeddingRenderSnapshot(String templateCode, int templateVersion, String locale,
        String bride, String groom, LocalDate primaryDate,
        String primaryVenue, String primaryCity, List<Ceremony> ceremonies, String hashtag, String closing,
        String sourceFingerprint) {
    WeddingRenderSnapshot { ceremonies = List.copyOf(ceremonies); }

    record Ceremony(long id, CeremonyType type, String title, LocalDate date, String start, String end,
            String venue, String city) {}
}
