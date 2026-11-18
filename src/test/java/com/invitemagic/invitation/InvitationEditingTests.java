package com.invitemagic.invitation;

import com.invitemagic.customer.Customer;
import com.invitemagic.event.WeddingEvent;
import com.invitemagic.invitation.dto.CreateInvitationRequest;
import com.invitemagic.invitation.dto.UpdateInvitationRequest;
import com.invitemagic.rendering.InvitationRenderer;
import com.invitemagic.rendering.SvgTemplateRenderer;
import com.invitemagic.template.InvitationTemplate;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@org.springframework.test.context.ContextConfiguration(initializers = com.invitemagic.AuthTestInitializer.class)
class InvitationEditingTests {
    @TempDir static Path storage;
    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("app.storage.location", () -> storage.toString());
    }

    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired InvitationEditingService editing;
    @Autowired InvitationService invitations;
    @Autowired InvitationRepository repository;
    @Autowired SvgTemplateRenderer svg;
    @Autowired WebApplicationContext context;
    @MockitoBean InvitationRenderer renderer;

    private MockMvc mvc;
    private TransactionTemplate tx;
    private Long customerId;
    private Long id;
    private Long eventId;
    private final List<Long> ownedTemplates = new ArrayList<>();
    private Path oldPng;
    private Path oldPdf;

    @BeforeEach
    void setUp() throws Exception {
        tx = new TransactionTemplate(transactionManager);
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        oldPng = Files.write(storage.resolve(UUID.randomUUID() + ".png"), com.invitemagic.TestAssets.oldPng());
        oldPdf = Files.write(storage.resolve(UUID.randomUUID() + ".pdf"), com.invitemagic.TestAssets.oldPdf());
        tx.executeWithoutResult(status -> {
            List<InvitationTemplate> golds = em.createQuery(
                    "select t from InvitationTemplate t where t.templateCode = 'ROYAL_GOLD'", InvitationTemplate.class)
                    .getResultList();
            InvitationTemplate gold = golds.isEmpty() ? template("ROYAL_GOLD", true) : golds.getFirst();
            assertTrue(gold.isActive(), "ROYAL_GOLD must be active for these tests");
            Customer customer = new Customer(UUID.randomUUID().toString().replace("-", "").substring(0, 15));
            customer.setCustomerName("Milestone 5 test");
            em.persist(customer);
            customerId = customer.getId();
            WeddingEvent event = new WeddingEvent(customer, "Ananya", "Arjun", LocalDate.of(2099, 2, 15), "Palace", "Delhi");
            em.persist(event);
            eventId = event.getId();
            Invitation invitation = new Invitation(event, gold);
            invitation.setFiles(oldPng.toString(), oldPdf.toString());
            em.persist(invitation);
            id = invitation.getId();
        });
        com.invitemagic.AuthTestInitializer.authenticate(customerId);
        doAnswer(call -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "Editing must render outside a DB transaction");
            return generated(call.getArgument(1), call.getArgument(3));
        })
                .when(renderer).render(any(), anyLong(), anyString(), any(), any());
    }

    private InvitationTemplate template(String code, boolean active) {
        InvitationTemplate template = BeanUtils.instantiateClass(InvitationTemplate.class);
        template.setTemplateCode(code);
        template.setTemplateName("Test " + code);
        template.setCategory("WEDDING");
        template.setActive(active);
        em.persist(template);
        ownedTemplates.add(template.getId());
        return template;
    }

    private static InvitationRenderer.GeneratedFiles generated(Long id, Path directory) throws IOException {
        Files.createDirectories(directory);
        return new InvitationRenderer.GeneratedFiles(
                Files.write(directory.resolve("invitation-" + id + ".png"), com.invitemagic.TestAssets.newPng()),
                Files.write(directory.resolve("invitation-" + id + ".pdf"), com.invitemagic.TestAssets.newPdf()));
    }

    @AfterEach
    void removeFixtures() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        tx.executeWithoutResult(status -> {
            if (customerId != null) {
                em.createQuery("delete from AssetVersion v where v.customerId=:id").setParameter("id",customerId).executeUpdate();
                em.createQuery("delete from GenerationOperation g where g.customerId=:id").setParameter("id",customerId).executeUpdate();
                em.createQuery("select i from Invitation i where i.event.customer.id = :customer", Invitation.class)
                        .setParameter("customer", customerId).getResultList().forEach(em::remove);
                em.flush();
                em.createQuery("select e from WeddingEvent e where e.customer.id = :customer", WeddingEvent.class)
                        .setParameter("customer", customerId).getResultList().forEach(em::remove);
                em.flush();
                em.remove(em.getReference(Customer.class, customerId));
            }
            for (Long templateId : ownedTemplates) em.remove(em.getReference(InvitationTemplate.class, templateId));
        });
    }

    private UpdateInvitationRequest venue(String venue) {
        UpdateInvitationRequest request = new UpdateInvitationRequest();
        request.setVenue(venue);
        return request;
    }

    private void assertOriginal() throws Exception {
        tx.executeWithoutResult(status -> {
            Invitation invitation = repository.findWithDetailsById(id).orElseThrow();
            assertEquals(eventId, invitation.getEvent().getId());
            assertEquals("Palace", invitation.getEvent().getVenue());
            assertEquals("GENERATED", invitation.getStatus());
            assertEquals(oldPng.toString(), invitation.getPngPath());
            assertEquals(oldPdf.toString(), invitation.getPdfPath());
            assertNull(invitation.getPngKey());assertNull(invitation.getPdfKey());
        });
        mvc.perform(get("/api/v1/invitations/" + id + "/image"))
                .andExpect(status().isOk()).andExpect(content().bytes(com.invitemagic.TestAssets.oldPng()));
        mvc.perform(get("/api/v1/invitations/" + id + "/pdf"))
                .andExpect(status().isOk()).andExpect(content().bytes(com.invitemagic.TestAssets.oldPdf()));
    }

    private long versionDirectoryCount() throws IOException {
        try (var paths = Files.list(storage)) { return paths.filter(Files::isDirectory).count(); }
    }

    @Test
    void partialEditKeepsIdAndOmittedValuesAndPublishesBothPaths() throws Exception {
        mvc.perform(patch("/api/v1/invitations/" + id).contentType("application/json")
                        .content("{\"venue\":\"New Palace\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.imageUrl").value("/api/v1/invitations/" + id + "/image"))
                .andExpect(jsonPath("$.pdfUrl").value("/api/v1/invitations/" + id + "/pdf"));
        tx.executeWithoutResult(status -> {
            Invitation invitation = repository.findWithDetailsById(id).orElseThrow();
            assertNotEquals(eventId, invitation.getEvent().getId());
            assertEquals("New Palace", invitation.getEvent().getVenue());
            assertEquals("Ananya", invitation.getEvent().getBrideName());
            assertEquals("Arjun", invitation.getEvent().getGroomName());
            assertEquals(LocalDate.of(2099, 2, 15), invitation.getEvent().getWeddingDate());
            assertEquals("Delhi", invitation.getEvent().getCity());
            assertEquals(customerId, invitation.getEvent().getCustomer().getId());
            assertEquals("Milestone 5 test", em.createQuery(
                    "select c.customerName from Customer c where c.id = :id", String.class)
                    .setParameter("id", customerId).getSingleResult());
            assertEquals(oldPng.toString(), invitation.getPngPath());assertEquals(oldPdf.toString(), invitation.getPdfPath());
            assertNotNull(invitation.getPngKey());assertNotNull(invitation.getPdfKey());
            assertEquals(assertDoesNotThrow(()->com.invitemagic.storage.AssetKey.parse(invitation.getPngKey())).version(),assertDoesNotThrow(()->com.invitemagic.storage.AssetKey.parse(invitation.getPdfKey())).version());
            assertEquals(1L, em.createQuery("select count(i) from Invitation i where i.event.customer.id = :c", Long.class)
                    .setParameter("c", customerId).getSingleResult());
        });
        assertArrayEquals(com.invitemagic.TestAssets.oldPng(), Files.readAllBytes(oldPng));
        mvc.perform(get("/api/v1/invitations/" + id + "/image"))
                .andExpect(status().isOk()).andExpect(content().bytes(com.invitemagic.TestAssets.newPng()));
        mvc.perform(get("/api/v1/invitations/" + id + "/pdf"))
                .andExpect(status().isOk()).andExpect(content().bytes(com.invitemagic.TestAssets.newPdf()));
    }

    @Test
    void switchingActiveTemplateUsesRealRoyalGoldRenderer() throws Exception {
        tx.executeWithoutResult(status -> em.find(Invitation.class, id).setTemplate(
                template("LEGACY_" + UUID.randomUUID().toString().substring(0, 8), true)));
        InvitationRenderer real = new InvitationRenderer(svg);
        doAnswer(call -> real.render(call.getArgument(0), call.getArgument(1), call.getArgument(2), call.getArgument(3), call.getArgument(4)))
                .when(renderer).render(any(), anyLong(), anyString(), any(), any());
        mvc.perform(patch("/api/v1/invitations/" + id).contentType("application/json")
                        .content("{\"templateCode\":\"ROYAL_GOLD\",\"brideName\":\"Meera\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.templateCode").value("ROYAL_GOLD"));
        assertNotNull(ImageIO.read(invitations.getFile(id, "image").toFile()));
        try (var pdf = org.apache.pdfbox.Loader.loadPDF(invitations.getFile(id, "pdf").toFile())) {
            assertEquals(1, pdf.getNumberOfPages());
        }
        verify(renderer).render(argThat(event -> event.getBrideName().equals("Meera")), eq(id), eq("ROYAL_GOLD"), any(), eq(com.invitemagic.rendering.CardLanguage.EN));
    }

    @Test
    void rejectsUnknownInactiveAndUnavailableTemplatesAndMissingId() throws Exception {
        String inactive = "INACTIVE_" + UUID.randomUUID().toString().substring(0, 8);
        String unavailable = "MISSING_" + UUID.randomUUID().toString().substring(0, 8);
        tx.executeWithoutResult(status -> { template(inactive, false); template(unavailable, true); });
        for (String code : List.of("UNKNOWN_CODE", inactive, unavailable)) {
            mvc.perform(patch("/api/v1/invitations/" + id).contentType("application/json")
                            .content("{\"templateCode\":\"" + code + "\"}"))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(patch("/api/v1/invitations/9223372036854775807").contentType("application/json")
                .content("{\"venue\":\"New Palace\"}")).andExpect(status().isNotFound());
        verifyNoInteractions(renderer);
        assertOriginal();
    }

    @Test
    void rejectsNullBlankMalformedAndForbiddenFields() throws Exception {
        for (String body : List.of("{}", "null", "{", "{\"venue\":\" \"}",
                "{\"venue\":\"" + "a".repeat(301) + "\"}", "{\"brideName\":\"" + "a".repeat(151) + "\"}",
                "{\"city\":\"\"}", "{\"weddingDate\":\"2099-02-15T18:30:00\"}",
                "{\"weddingDate\":\"2099-02-30\"}", "{\"weddingDate\":\"2000-01-01\"}",
                "{\"templateCode\":\"../../etc\"}", "{\"customerId\":1}", "{\"eventId\":1}",
                "{\"status\":\"GENERATED\"}", "{\"pngPath\":\"x\"}")) {
            mvc.perform(patch("/api/v1/invitations/" + id).contentType("application/json").content(body))
                    .andExpect(result -> assertEquals(400, result.getResponse().getStatus(), body));
        }
        for (String field : List.of("brideName", "groomName", "weddingDate", "venue", "city", "templateCode")) {
            mvc.perform(patch("/api/v1/invitations/" + id).contentType("application/json")
                    .content("{\"" + field + "\":null}")).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(renderer);
        assertOriginal();
    }

    @Test
    void rendererFailureRemovesPartialOutputAndRetainsOldDownloads() throws Exception {
        long directories = versionDirectoryCount();
        doAnswer(call -> {
            Path output = call.getArgument(3);
            Files.write(output.resolve("invitation-" + id + ".png"), new byte[]{42});
            throw new IOException("Simulated PDF failure");
        }).when(renderer).render(any(), anyLong(), anyString(), any(), any());
        mvc.perform(patch("/api/v1/invitations/" + id).contentType("application/json")
                .content("{\"venue\":\"New\"}")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value(
                        "Regeneration could not be completed; reload invitation details before retrying"));
        assertOriginal();
        assertEquals(directories, versionDirectoryCount());
    }

    @Test
    void emptyPdfPreventsPublishingBothFiles() throws Exception {
        long directories = versionDirectoryCount();
        doAnswer(call -> {
            Path output = call.getArgument(3);
            return new InvitationRenderer.GeneratedFiles(
                    Files.write(output.resolve("invitation-" + id + ".png"), new byte[]{42}),
                    Files.createFile(output.resolve("invitation-" + id + ".pdf")));
        }).when(renderer).render(any(), anyLong(), anyString(), any(), any());
        assertEquals(500, assertThrows(ResponseStatusException.class,
                () -> editing.update(id, venue("New"))).getStatusCode().value());
        assertOriginal();
        assertEquals(directories, versionDirectoryCount());
    }

    @Test
    void databaseFailureRollsBackMetadataAndCleansNewFiles() throws Exception {
        long directories = versionDirectoryCount();
        // Force a database-level failure using a direct service value that HTTP validation prevents.
        assertEquals(500, assertThrows(ResponseStatusException.class,
                () -> editing.update(id, venue("x".repeat(1000)))).getStatusCode().value());
        assertOriginal();
        assertEquals(directories, versionDirectoryCount());
    }

    @Test
    void simultaneousEditsHaveOneWinnerAndOneConflict() throws Exception {
        long directories = versionDirectoryCount();
        CyclicBarrier barrier = new CyclicBarrier(2);
        doAnswer(call -> {
            var files = generated(id, call.getArgument(3));
            barrier.await(20, TimeUnit.SECONDS);
            return files;
        }).when(renderer).render(any(), anyLong(), anyString(), any(), any());
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> results = new ArrayList<>();
            for (String venue : List.of("First", "Second")) {
                results.add(executor.submit(() -> {
                    com.invitemagic.AuthTestInitializer.authenticate(customerId);
                    try { editing.update(id, venue(venue)); return 200; }
                    catch (ResponseStatusException e) { return e.getStatusCode().value(); }
                    finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
                }));
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) statuses.add(result.get(30, TimeUnit.SECONDS));
            statuses.sort(Integer::compareTo);
            assertEquals(List.of(200, 409), statuses);
        }
        assertEquals(directories + 1, versionDirectoryCount());
        assertTrue(Files.exists(oldPng));
        assertTrue(Files.exists(invitations.getFile(id, "image")));
        assertTrue(Files.exists(invitations.getFile(id, "pdf")));
    }

    @Test
    void sharedEventAndOtherInvitationAreUnchanged() {
        Long otherId = tx.execute(status -> {
            Invitation original = em.find(Invitation.class, id);
            Invitation other = new Invitation(original.getEvent(), original.getTemplate());
            other.setFiles(oldPng.toString(), oldPdf.toString());
            em.persist(other);
            return other.getId();
        });
        editing.update(id, venue("Private venue"));
        tx.executeWithoutResult(status -> {
            Invitation other = repository.findWithDetailsById(otherId).orElseThrow();
            assertEquals(eventId, other.getEvent().getId());
            assertEquals("Palace", other.getEvent().getVenue());
            assertEquals(oldPng.toString(), other.getPngPath());
            assertEquals("Palace", em.find(WeddingEvent.class, eventId).getVenue());
            assertEquals(2L, em.createQuery("select count(i) from Invitation i where i.event.customer.id = :c", Long.class)
                    .setParameter("c", customerId).getSingleResult());
        });
    }

    @Test
    void rejectsProcessingInvitation() throws Exception {
        tx.executeWithoutResult(status -> em.find(Invitation.class, id).setStatus("PROCESSING"));
        mvc.perform(patch("/api/v1/invitations/" + id).contentType("application/json")
                .content("{\"venue\":\"New\"}")).andExpect(status().isConflict());
        verifyNoInteractions(renderer);
    }

    @Test
    void oldDownloadsRemainAvailableWhileNewAssetsAreStaged() throws Exception {
        doAnswer(call -> {
            var files = generated(id, call.getArgument(3));
            assertOriginal();
            return files;
        }).when(renderer).render(any(), anyLong(), anyString(), any(), any());
        editing.update(id, venue("New Palace"));
        assertArrayEquals(com.invitemagic.TestAssets.newPng(), Files.readAllBytes(invitations.getFile(id, "image")));
    }

    @Test
    void rendererCannotPublishPathsOutsideItsVersionDirectory() throws Exception {
        long directories = versionDirectoryCount();
        doReturn(new InvitationRenderer.GeneratedFiles(oldPng, oldPdf))
                .when(renderer).render(any(), anyLong(), anyString(), any(), any());
        assertEquals(500, assertThrows(ResponseStatusException.class,
                () -> editing.update(id, venue("New"))).getStatusCode().value());
        assertOriginal();
        assertEquals(directories, versionDirectoryCount());
    }

    @Test
    void existingCreationCatalogPreviewListingDetailsAndDownloadsStillWork() throws Exception {
        // Initial generation now validates real PNG/PDF contents, not just nonempty test bytes.
        doAnswer(call -> new InvitationRenderer(svg).render(call.getArgument(0),call.getArgument(1),call.getArgument(2),call.getArgument(3),call.getArgument(4)))
                .when(renderer).render(any(), anyLong(), anyString(), any(), any());
        // Ownership comes from the authenticated principal. The optional legacy phone must still satisfy the DTO contract.
        var created = invitations.createInvitation(new CreateInvitationRequest(null, "Ignored existing customer",
                "Ananya", "Arjun", LocalDate.of(2099, 2, 15), "Palace", "Delhi", "ROYAL_GOLD"));
        assertNotEquals(id, created.invitationId());
        mvc.perform(get("/api/v1/templates")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/templates/ROYAL_GOLD/preview"))
                .andExpect(status().isOk()).andExpect(content().contentType("image/png"));
        mvc.perform(get("/api/v1/invitations?size=1")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/invitations/" + created.invitationId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.templateCode").value("ROYAL_GOLD"));
        for (String type : List.of("image", "pdf")) {
            mvc.perform(get("/api/v1/invitations/" + created.invitationId() + "/" + type))
                    .andExpect(status().isOk());
        }
    }
}
