package com.invitemagic.microsite;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.billing.ProjectAccess;
import static com.invitemagic.billing.BillingSettings.Capability.WEBSITE;
import static com.invitemagic.billing.BillingSettings.Capability.RSVP;
import com.invitemagic.cinematic.PublishedVideos;
import com.invitemagic.event.WeddingEvent;
import com.invitemagic.event.WeddingEventRepository;
import com.invitemagic.event.ceremony.CeremonyService;
import com.invitemagic.guest.InvitationGuestRepository;
import com.invitemagic.invitation.Invitation;
import com.invitemagic.invitation.InvitationRepository;
import com.invitemagic.invitation.StoredInvitationFiles;
import com.invitemagic.rsvp.RsvpSettingsRepository;
import com.invitemagic.sharing.InvitationShareService;
import com.invitemagic.storage.AssetKey;
import com.invitemagic.storage.AssetKind;
import com.invitemagic.storage.AssetReference;
import com.invitemagic.storage.AssetVersionRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static com.invitemagic.microsite.MicrositeModels.*;

@Service
class MicrositeService {
    private final MicrositeStore store;
    private final MicrositeOrigin origin;
    private final CurrentCustomer current;
    private final InvitationRepository invitations;
    private final WeddingEventRepository weddings;
    private final CeremonyService ceremonies;
    private final AssetVersionRepository cards;
    private final StoredInvitationFiles cardFiles;
    private final PublishedVideos videos;
    private final InvitationShareService shares;
    private final InvitationGuestRepository guests;
    private final RsvpSettingsRepository rsvp;
    private final ProjectAccess access;

    MicrositeService(MicrositeStore store, MicrositeOrigin origin, CurrentCustomer current,
            InvitationRepository invitations, WeddingEventRepository weddings, CeremonyService ceremonies,
            AssetVersionRepository cards, StoredInvitationFiles cardFiles, PublishedVideos videos, InvitationShareService shares,
            InvitationGuestRepository guests, RsvpSettingsRepository rsvp,ProjectAccess access) {
        this.store = store; this.origin = origin; this.current = current; this.invitations = invitations;
        this.weddings = weddings; this.ceremonies = ceremonies; this.cards = cards; this.cardFiles = cardFiles; this.videos = videos;
        this.shares = shares; this.guests = guests; this.rsvp = rsvp;
        this.access=access;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    State state(long id) { return state(owned(id, false), store.site(id).orElse(null)); }

    @Transactional
    State save(long id, Save input) {
        if (input.draft() == null || input.version() == null || input.version() < 0) throw invalid();
        Invitation invitation = owned(id, true);
        Draft draft = input.draft().normalized();
        Site site = store.site(id).orElse(null);
        long version = site == null ? 0 : site.version();
        if (input.version() != version || (site != null && site.slugLocked() && !site.slug().equals(draft.slug()))) throw stale();
        try { store.save(id, version, draft); }
        catch (DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT, "Wedding website address is unavailable"); }
        return state(invitation, site(id));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Preview preview(long id) {
        Invitation invitation = owned(id, false);
        Snapshot snapshot = snapshot(invitation, invitation.getEvent(), site(id), false);
        Content content = snapshot.content();
        String path = "/api/v1/invitations/" + id + "/microsite/preview/assets/";
        String query = "?revision=" + snapshot.fingerprint();
        return new Preview(content, snapshot.fingerprint(), content.card() ? path + "png" + query : null,
                content.card() ? path + "pdf" + query : null, content.video() ? path + "video" + query : null);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Media previewMedia(long id, String revision, String kind) {
        Invitation invitation = owned(id, false);
        Snapshot candidate = snapshot(invitation, invitation.getEvent(), site(id), false);
        if (!candidate.fingerprint().equals(revision)) throw missing();
        return media(id, current.customerId(), kind, candidate.cardVersion(), candidate.videoJob(), candidate.videoDigest());
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    PublishResult publish(long id, Publish input, String key) {
        validate(input, key);
        Invitation invitation = owned(id, true);
        access.requireInvitation(id,WEBSITE);
        // Ceremony updates and copy-on-write take the invitation before the wedding lock.
        WeddingEvent event = weddings.lockForUpdate(invitation.getEvent().getId()).orElseThrow(MicrositeModels::missing);
        Site site = site(id);
        if(site.draft().rsvp()) access.requireInvitation(id,RSVP);
        String requestDigest = hash(store.encode(input));
        var retry = store.retry(id, key);
        if (retry.isPresent()) {
            if (!requestDigest.equals(retry.get().requestDigest())) throw stale();
            return result(site.slug(), retry.get());
        }
        if (input.version() != site.version()) throw stale();
        if (!site.draft().names() || !site.draft().date()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Approve both names and the wedding date before publishing");
        }
        Snapshot snapshot = snapshot(invitation, event, site, true);
        if (!input.fingerprint().equals(snapshot.fingerprint())) throw stale();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var row = new Publication(UUID.randomUUID().toString(), id, site.version() + 1, requestDigest, snapshot.content(),
                snapshot.cardVersion(), snapshot.videoJob(), snapshot.videoDigest(), now);
        store.insert(row, key);
        store.point(id, site.version(), row.id());
        return result(site.slug(), row);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    void verifyBeforePublish(long id, Publish input, String key) {
        validate(input, key);
        Invitation invitation = owned(id, false);
        access.requireInvitation(id,WEBSITE);
        if (store.retry(id, key).isPresent()) return;
        Site site = site(id);
        if (input.version() != site.version()) throw stale();
        Snapshot prepared = snapshot(invitation, invitation.getEvent(), site, false);
        if (!input.fingerprint().equals(prepared.fingerprint())) throw stale();
        // File integrity checks run before the write transaction takes invitation or asset locks.
        try {
            if (prepared.cardVersion() != null) {
                var reference = media(id, current.customerId(), "png", prepared.cardVersion(), null, null).card();
                for (boolean pdf : List.of(false, true)) {
                    try (var inputStream = cardFiles.download(reference, pdf).resource().getInputStream()) {
                        if (inputStream.read() == -1) throw assetUnavailable();
                    }
                }
            }
            if (prepared.videoJob() != null) videos.verify(id, current.customerId(), prepared.videoJob(), prepared.videoDigest());
        } catch (IOException | ResponseStatusException e) { throw assetUnavailable(); }
    }

    private static void validate(Publish input, String key) {
        if (!isUuid(key) || input.version() == null || input.version() < 1 || input.fingerprint() == null
                || !input.fingerprint().matches("[a-f0-9]{64}")) throw invalid();
    }

    @Transactional
    State unpublish(long id, Revoke input) {
        Invitation invitation = owned(id, true);
        Site site = site(id);
        if (input.version() == null || input.version() != site.version()) throw stale();
        if (site.active() != null) store.point(id, site.version(), null);
        return state(invitation, site(id));
    }

    @Transactional(readOnly = true)
    Published published(String slug) {
        Publication row = active(slug);
        return new Published(row.content(), row.id());
    }

    boolean isPublic(String slug) {
        return validSlug(slug) && store.active(slug).filter(row->access.allowsInvitation(row.invitationId(),WEBSITE)).isPresent();
    }

    record Media(long invitation, long customer, AssetReference card, String videoJob, String digest) {}

    @Transactional(readOnly = true)
    Media media(String slug, String revision, String kind) {
        Publication row = active(slug);
        if (!row.id().equals(revision)) throw missing();
        Invitation invitation = invitations.findWithDetailsById(row.invitationId()).orElseThrow(MicrositeModels::missing);
        if (!"GENERATED".equals(invitation.getStatus())) throw missing();
        return media(row.invitationId(), invitation.getEvent().getCustomer().getId(), kind,
                row.content().card() ? row.cardVersion() : null, row.content().video() ? row.videoJob() : null, row.videoDigest());
    }

    private Media media(long invitation, long customer, String kind, String version, String job, String digest) {
        if (kind.equals("video") && job != null) return new Media(invitation, customer, null, job, digest);
        if (!(kind.equals("png") || kind.equals("pdf")) || version == null) throw missing();
        return new Media(invitation, customer, new AssetReference(invitation, "GENERATED",
                AssetKey.of(version, AssetKind.PNG), AssetKey.of(version, AssetKind.PDF), null, null), null, null);
    }

    @Transactional(readOnly = true)
    GuestEligibility eligibility(String slug, String token) {
        Publication row = active(slug);
        if (!row.content().rsvp() || !access.allowsInvitation(row.invitationId(),RSVP) || !rsvpOpen(row.invitationId()) || token == null) throw missing();
        try {
            var share = shares.guestAccess(token);
            if (!share.getInvitation().getId().equals(row.invitationId())) throw missing();
            var guest = guests.findByIdAndInvitationIdAndDeletedFalse(share.getGuestId(), row.invitationId())
                    .orElseThrow(MicrositeModels::missing);
            int max = rsvp.findById(row.invitationId()).orElseThrow(MicrositeModels::missing).getMaxPartySize();
            return new GuestEligibility(Math.min(guest.getInvitedSeats(), max));
        } catch (ResponseStatusException e) { throw missing(); }
    }

    private record Snapshot(Content content, String fingerprint, String cardVersion, String videoJob, String videoDigest) {}

    private Snapshot snapshot(Invitation invitation, WeddingEvent event, Site site, boolean lockCard) {
        if (!"GENERATED".equals(invitation.getStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Generate your invitation first");
        long id = invitation.getId();
        Draft draft = site.draft();
        var schedule = ceremonies.get(id);
        var approved = schedule.ceremonies().stream().filter(item -> draft.ceremonies().contains(item.id()))
                .map(item -> new Ceremony(item.title(), item.ceremonyDate(), item.startTime(), item.endTime(),
                        draft.ceremonyVenues() ? new Venue(item.venueName(), item.venueAddress(), item.city(),
                                draft.ceremonyDirections() ? safeMap(item.mapUrl()) : null) : null)).toList();
        if (approved.size() != draft.ceremonies().size()) throw stale();
        String card = draft.card() ? cardVersion(invitation, lockCard).orElseThrow(MicrositeService::assetUnavailable) : null;
        String job = draft.videoJob();
        String videoDigest = job == null ? null : videos.digest(id, current.customerId(), job).orElseThrow(MicrositeService::assetUnavailable);
        var venue = draft.venue() ? new Venue(event.getVenue(), null, event.getCity(), safeMap(draft.mapUrl())) : null;
        Content content = new Content(draft.theme(), 1, draft.locale(), draft.names() ? event.getBrideName() : null,
                draft.names() ? event.getGroomName() : null, draft.date() ? event.getWeddingDate() : null,
                countdown(event.getWeddingDate(), draft), draft.countdownZone(), venue, approved, draft.story(), draft.closing(),
                draft.hashtag(), card != null, job != null, draft.rsvp());
        if (store.encode(content).getBytes(StandardCharsets.UTF_8).length > 55 * 1024) throw invalid();
        String fingerprint = hash(store.encode(Arrays.asList(site.version(), event.getId(), schedule.scheduleVersion(),
                draft, content, card, job, videoDigest)));
        return new Snapshot(content, fingerprint, card, job, videoDigest);
    }

    static Instant countdown(LocalDate date, Draft draft) {
        if (draft.countdownTime() == null) return null;
        LocalDateTime local = date.atTime(LocalTime.parse(draft.countdownTime()));
        List<ZoneOffset> offsets = ZoneId.of(draft.countdownZone()).getRules().getValidOffsets(local);
        if (offsets.size() != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a countdown time outside the daylight saving change");
        }
        return local.toInstant(offsets.getFirst());
    }

    private Optional<String> cardVersion(Invitation invitation, boolean lock) {
        if (!"GENERATED".equals(invitation.getStatus())) return Optional.empty();
        try {
            var png = AssetKey.parse(invitation.getPngKey());
            var pdf = AssetKey.parse(invitation.getPdfKey());
            if (png.kind() != AssetKind.PNG || pdf.kind() != AssetKind.PDF || !png.version().equals(pdf.version())) return Optional.empty();
            return (lock ? cards.lock(png.version()) : cards.findById(png.version()))
                    .filter(card -> Objects.equals(invitation.getId(), card.getInvitationId()) && card.getState().equals("PUBLISHED"))
                    .map(card -> png.version());
        } catch (IOException e) { return Optional.empty(); }
    }

    private boolean rsvpOpen(long id) {
        return rsvp.findById(id).filter(config -> config.isEnabled()
                && (config.getDeadline() == null || config.getDeadline().isAfter(Instant.now()))).isPresent();
    }

    private State state(Invitation invitation, Site site) {
        boolean ready = cardVersion(invitation, false).isPresent();
        if (site == null) return new State(0, null, suggestedSlug(invitation.getEvent()), false, null, null, false, ready);
        Publication active = site.active() == null ? null : store.active(site.slug())
                .filter(row->access.allowsInvitation(row.invitationId(),WEBSITE)).orElse(null);
        return new State(site.version(), site.draft(), site.slug(), site.slugLocked(), active == null ? null : origin.link(site.slug()),
                active == null ? null : active.publishedAt(), active != null && active.content().rsvp(), ready);
    }

    private Invitation owned(long id, boolean locked) {
        long customer = current.customerId();
        return (locked ? invitations.findOwnedForUpdate(id, customer) : invitations.findByIdAndEventCustomerId(id, customer))
                .orElseThrow(() -> current.notFound(id));
    }

    private Site site(long id) { return store.site(id).orElseThrow(MicrositeModels::stale); }

    private Publication active(String slug) {
        if (!validSlug(slug)) throw missing();
        return store.active(slug).filter(row->access.allowsInvitation(row.invitationId(),WEBSITE)).orElseThrow(MicrositeModels::missing);
    }

    private PublishResult result(String slug, Publication publication) {
        return new PublishResult(publication.version(), publication.id(), origin.link(slug), publication.publishedAt());
    }

    private static String suggestedSlug(WeddingEvent event) {
        String names = Normalizer.normalize(event.getBrideName() + " " + event.getGroomName(), Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        if (names.length() > 40) names = names.substring(0, 40).replaceAll("-$", "");
        return (names.isEmpty() ? "wedding" : names) + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static ResponseStatusException assetUnavailable() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Selected wedding website media is unavailable");
    }
}
