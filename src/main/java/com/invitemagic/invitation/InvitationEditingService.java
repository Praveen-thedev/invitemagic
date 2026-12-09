package com.invitemagic.invitation;

import com.invitemagic.customer.CustomerRepository;
import com.invitemagic.event.WeddingEvent;
import com.invitemagic.event.ceremony.CeremonyService;
import com.invitemagic.event.WeddingEventRepository;
import com.invitemagic.invitation.dto.InvitationDetailResponse;
import com.invitemagic.invitation.dto.UpdateInvitationRequest;
import com.invitemagic.rendering.InvitationRenderer;
import com.invitemagic.rendering.CardLanguage;
import com.invitemagic.template.InvitationTemplate;
import com.invitemagic.template.TemplateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicBoolean;
import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.billing.ProjectEntitlements;
import com.invitemagic.billing.BillingSettings.Feature;
import com.invitemagic.cinematic.PremiumFamilies;
import com.invitemagic.storage.*;
import com.invitemagic.invitation.generation.GenerationFiles;
import com.invitemagic.personalization.CouplePhotos;
import com.invitemagic.personalization.InvitationPersonalizations;
import com.invitemagic.personalization.Personalization.Design;

@Service
public class InvitationEditingService {
    private static final Logger log = LoggerFactory.getLogger(InvitationEditingService.class);
    private final InvitationRepository invitations;
    private final WeddingEventRepository events;
    private final CustomerRepository customers;
    private final TemplateService templates;
    private final InvitationRenderer renderer;
    private final InvitationService invitationService;
    private final PlatformTransactionManager transactionManager;
    private final Path storage;
    private final CurrentCustomer currentCustomer;
    private final AssetPublication assetPublication;
    private final AssetCatalog assetCatalog;
    private final GenerationFiles generationFiles;
    private final CeremonyService ceremonies;
    private final InvitationPersonalizations personalizations;
    private final CouplePhotos photos;
    private final ProjectEntitlements entitlements;

    public InvitationEditingService(InvitationRepository invitations, WeddingEventRepository events,
            CustomerRepository customers, TemplateService templates,
            InvitationRenderer renderer, InvitationService invitationService,
            PlatformTransactionManager transactionManager,
            CurrentCustomer currentCustomer,
            @Value("${app.assets.root:${app.storage.location}}") String storageLocation,
            AssetPublication assetPublication,AssetCatalog assetCatalog,GenerationFiles generationFiles,CeremonyService ceremonies,
            InvitationPersonalizations personalizations,CouplePhotos photos, ProjectEntitlements entitlements) {
        this.invitations = invitations;
        this.events = events;
        this.customers = customers;
        this.templates = templates;
        this.renderer = renderer;
        this.invitationService = invitationService;
        this.transactionManager = transactionManager;
        this.currentCustomer = currentCustomer;
        this.storage = Path.of(storageLocation).toAbsolutePath().normalize();
        this.assetPublication=assetPublication;this.assetCatalog=assetCatalog;this.generationFiles=generationFiles;
        this.ceremonies=ceremonies;
        this.personalizations=personalizations;this.photos=photos;
        this.entitlements=entitlements;
    }

    // Expensive rendering must not inherit a caller's open database transaction.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public InvitationDetailResponse update(Long id, UpdateInvitationRequest request) {
        Long customerId = currentCustomer.customerId();
        if (request.isEmpty()) {
            throw error(HttpStatus.BAD_REQUEST, "Provide at least one editable field");
        }
        TransactionTemplate read = new TransactionTemplate(transactionManager);
        read.setReadOnly(true);
        Prepared prepared = read.execute(tx -> {
            Invitation invitation = invitations.findByIdAndEventCustomerId(id, customerId)
                    .orElseThrow(() -> currentCustomer.notFound(id));
            if (!"GENERATED".equals(invitation.getStatus())) {
                throw error(HttpStatus.CONFLICT, "Only generated invitations can be edited");
            }
            Snapshot snapshot = Snapshot.of(invitation);
            String code = request.getTemplateCode() == null
                    ? invitation.getTemplate().getTemplateCode() : request.getTemplateCode();
            entitlements.requireInvitation(id, customerId, Feature.CARD);
            if (PremiumFamilies.forCard(code) != null) entitlements.requireInvitation(id, customerId, Feature.PREMIUM);
            InvitationTemplate template = activeTemplate(code);
            Design design=personalizations.forInvitation(id);
            if (design != null) entitlements.requireInvitation(id, customerId, Feature.PERSONALIZE);
            if(design!=null && !design.card().equals(code))
                throw error(HttpStatus.CONFLICT,"Create a new Studio draft to change a personalized template");
            WeddingEvent event = new WeddingEvent(null,
                    value(request.getBrideName(), snapshot.bride()),
                    value(request.getGroomName(), snapshot.groom()),
                    value(request.getWeddingDate(), snapshot.date()),
                    value(request.getVenue(), snapshot.venue()),
                    value(request.getCity(), snapshot.city()));
            return new Prepared(snapshot, event, template.getId(), code, invitation.cardLanguage(),design);
        });

        Path directory = null;
        String version=java.util.UUID.randomUUID().toString();
        AtomicBoolean transactionOwnsCleanup = new AtomicBoolean();
        try {
            Files.createDirectories(storage);
            directory = Files.createTempDirectory(storage, "invitation-" + id + "-v-");
            Path output = directory;
            InvitationRenderer.GeneratedFiles files = prepared.design()==null?renderer.render(
                    prepared.event(), id, prepared.templateCode(), output, prepared.language()):renderer.render(
                    prepared.event(), id, prepared.templateCode(), output, prepared.language(),photos.art(prepared.design()));
            verifyFile(files.png(), output.resolve("invitation-" + id + ".png"));
            verifyFile(files.pdf(), output.resolve("invitation-" + id + ".pdf"));
            generationFiles.validate(id,output,files);
            StoredAssetPair stored=assetPublication.prepare(id,customerId,null,version,files.png(),files.pdf());

            TransactionTemplate write = new TransactionTemplate(transactionManager);
            return write.execute(tx -> {
                Invitation current = invitations.findOwnedForUpdate(id, customerId)
                        .orElseThrow(() -> currentCustomer.notFound(id));
                WeddingEvent source = events.lockForUpdate(current.getEvent().getId())
                        .orElseThrow(() -> currentCustomer.notFound(id));
                if (!prepared.snapshot().equals(Snapshot.of(current))) {
                    throw error(HttpStatus.CONFLICT, "Invitation changed during rendering; reload and retry");
                }
                InvitationTemplate template = activeTemplate(prepared.templateCode());
                if (!template.getId().equals(prepared.templateId())) {
                    throw error(HttpStatus.CONFLICT, "Template changed during rendering; reload and retry");
                }
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        if (status == STATUS_ROLLED_BACK) {
                            cleanup(output, id);
                            try{assetCatalog.abandon(version);}catch(RuntimeException failure){log.warn("event=edit_asset_release_uncertain invitationId={}",id);}
                        } else if (status == STATUS_UNKNOWN) {
                            // Preserve files: commit outcome is uncertain and DB may reference them.
                            log.error("Unknown commit outcome for invitation {}; retaining {}", id, output);
                        }
                    }
                });
                transactionOwnsCleanup.set(true);
                // Copy-on-write protects every other invitation referencing the original event.
                WeddingEvent event = prepared.event();
                WeddingEvent ownedEvent = new WeddingEvent(
                        customers.getReferenceById(prepared.snapshot().customerId()),
                        event.getBrideName(), event.getGroomName(), event.getWeddingDate(),
                        event.getVenue(), event.getCity());
                events.save(ownedEvent);
                ceremonies.copyForInvitationEdit(source, ownedEvent);
                current.setEvent(ownedEvent);
                current.setTemplate(template);
                assetCatalog.publish(current,stored);
                current.setStatus("GENERATED");
                invitations.flush();
                return invitationService.toDetailResponse(current);
            });
        } catch (ResponseStatusException e) {
            throw e;
        } catch (PessimisticLockingFailureException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Invitation is being updated; retry", e);
        } catch (Exception e) {
            log.error("Regeneration failed for invitation {}", id, e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Regeneration could not be completed; reload invitation details before retrying", e);
        } finally {
            if (directory != null && !transactionOwnsCleanup.get()) {
                cleanup(directory, id);
                try{assetCatalog.abandon(version);}catch(RuntimeException failure){log.warn("event=edit_asset_release_uncertain invitationId={}",id);}
            }
        }
    }

    private InvitationTemplate activeTemplate(String code) {
        return templates.requireAvailableActiveTemplate(code);
    }

    private static void verifyFile(Path actual, Path expected) throws IOException {
        if (!expected.equals(actual.toAbsolutePath().normalize())
                || !Files.isRegularFile(actual, LinkOption.NOFOLLOW_LINKS) || Files.size(actual) == 0) {
            throw new IOException("Renderer did not produce the expected nonempty file pair");
        }
    }

    private void cleanup(Path directory, Long id) {
        // Delete only known files in the directory allocated by this request, never stored/client paths.
        if (!directory.toAbsolutePath().normalize().getParent().equals(storage)) {
            log.error("Refusing cleanup outside invitation storage: {}", directory);
            return;
        }
        try {
            Files.deleteIfExists(directory.resolve("invitation-" + id + ".png"));
            Files.deleteIfExists(directory.resolve("invitation-" + id + ".pdf"));
            Files.deleteIfExists(directory);
        } catch (IOException e) {
            log.warn("Could not clean unpublished assets in {}", directory, e);
        }
    }

    private static <T> T value(T update, T original) { return update == null ? original : update; }
    private static ResponseStatusException error(HttpStatus status, String reason) {
        return new ResponseStatusException(status, reason);
    }

    private record Prepared(Snapshot snapshot, WeddingEvent event, Long templateId, String templateCode, CardLanguage language,Design design) {}

    // Compared under a DB row lock; changed event IDs and immutable file paths act as a revision token.
    private record Snapshot(Long eventId, Long customerId, Long templateId, String status,
                            String pngKey,String pdfKey,
                            String png, String pdf, String bride, String groom, LocalDate date,
                            String venue, String city) {
        static Snapshot of(Invitation invitation) {
            WeddingEvent event = invitation.getEvent();
            return new Snapshot(event.getId(), event.getCustomer().getId(), invitation.getTemplate().getId(),
                    invitation.getStatus(),invitation.getPngKey(),invitation.getPdfKey(), invitation.getPngPath(), invitation.getPdfPath(),
                    event.getBrideName(), event.getGroomName(), event.getWeddingDate(), event.getVenue(), event.getCity());
        }
    }
}
