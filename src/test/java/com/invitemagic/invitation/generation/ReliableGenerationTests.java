package com.invitemagic.invitation.generation;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.customer.Customer;
import com.invitemagic.invitation.*;
import com.invitemagic.invitation.dto.*;
import com.invitemagic.rendering.InvitationRenderer;
import com.invitemagic.template.InvitationTemplateRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"app.generation.retry-backoff-seconds=0","app.generation.lease-seconds=30"})
@ContextConfiguration(initializers=AuthTestInitializer.class)
class ReliableGenerationTests {
    @TempDir static Path storage;
    @DynamicPropertySource static void storage(DynamicPropertyRegistry p) { p.add("app.storage.location",()->storage.toString()); }
    @Autowired InvitationService invitations;
    @Autowired InvitationRepository invitationRows;
    @Autowired InvitationTemplateRepository templates;
    @Autowired GenerationOperationRepository operations;
    @Autowired GenerationFiles files;
    @Autowired GenerationReconciler reconciler;
    @Autowired PlatformTransactionManager manager;
    @Autowired EntityManager em;
    @Autowired WebApplicationContext context;
    @Autowired JsonMapper json;
    @MockitoSpyBean InvitationRenderer renderer;
    @MockitoSpyBean GenerationPublisher publisher;
    @MockitoSpyBean GenerationTransactions transactions;
    @MockitoBean(name="generationClock") Clock clock;
    private AtomicReference<Instant> now;
    private TransactionTemplate tx;
    private final List<Long> customers=new ArrayList<>();
    private Long customer;
    private MockMvc mvc;
    private final CreateInvitationRequest request=new CreateInvitationRequest(null,null,"Ananya & Family","Arjun",LocalDate.of(2099,2,15),"Palace","Delhi","ROYAL_GOLD");

    @BeforeEach void setUp() throws Exception {
        now=new AtomicReference<>(Instant.now()); when(clock.instant()).thenAnswer(c->now.get());
        tx=new TransactionTemplate(manager);
        customer=customer(); AuthTestInitializer.authenticate(customer);
        mvc=MockMvcBuilders.webAppContextSetup(context).build();
        doAnswer(call->{
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive(),"Initial render must not hold a database transaction");
            return call.callRealMethod();
        }).when(renderer).render(any(),anyLong(),anyString(),any());
    }
    private Long customer() {
        Long id=tx.execute(s->{var c=new Customer(UUID.randomUUID().toString().replace("-","").substring(0,15)); em.persist(c); return c.getId();});
        customers.add(id); return id;
    }
    @AfterEach void cleanup() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        tx.executeWithoutResult(s->{for(Long id:customers) {
            em.createQuery("delete from AssetVersion v where v.customerId=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from GenerationOperation g where g.customerId=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from Invitation i where i.event.customer.id=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from WeddingEvent e where e.customer.id=:id").setParameter("id",id).executeUpdate();
            em.remove(em.getReference(Customer.class,id));
        }});
    }
    private GenerationOperation row(String key) { return operations.findByCustomerIdAndKeyHash(customer,GenerationRequest.keyHash(key,false)).orElseThrow(); }
    private void oneIdentity() {
        Long invitationCount=tx.execute(s->em.createQuery("select count(i) from Invitation i where i.event.customer.id=:id",Long.class).setParameter("id",customer).getSingleResult());
        Long eventCount=tx.execute(s->em.createQuery("select count(e) from WeddingEvent e where e.customer.id=:id",Long.class).setParameter("id",customer).getSingleResult());
        assertEquals(1L,invitationCount.longValue()); assertEquals(1L,eventCount.longValue());
    }
    private void ready(InvitationResponse response) throws Exception {
        assertEquals("GENERATED",response.status());
        assertNotNull(ImageIO.read(invitations.getFile(response.invitationId(),"image").toFile()));
        try(var pdf=org.apache.pdfbox.Loader.loadPDF(invitations.getFile(response.invitationId(),"pdf").toFile())) { assertEquals(1,pdf.getNumberOfPages()); }
    }
    private void deniedFiles(Long id) throws Exception {
        assertEquals(404,assertThrows(ResponseStatusException.class,()->invitations.getFile(id,"image")).getStatusCode().value());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->invitations.getFile(id,"pdf")).getStatusCode().value());
        assertNull(invitations.getInvitation(id).imageUrl()); assertNull(invitations.getInvitation(id).pdfUrl());
    }
    private GenerationTransactions.Claim reserve(String key) {
        return transactions.claim(customer,GenerationRequest.keyHash(key,false),GenerationRequest.of(request).fingerprint(),
                GenerationRequest.of(request),templates.findByTemplateCodeAndActiveTrue("ROYAL_GOLD").orElseThrow().getId());
    }

    @Test void localizedCreationValidatesLanguageAndRetriesThePersistedHindiCard() throws Exception {
        String key = UUID.randomUUID().toString();
        String url = "/api/v1/invitations";
        String legacy = """
                {"brideName":"श्री प्रिया & Riya","groomName":"अर्जुन","weddingDate":"2099-02-15",
                 "venue":"क्षेत्र <Hall>","city":"नई दिल्ली","templateCode":"ROYAL_GOLD"}
                """.strip();
        String prefix = legacy.substring(0, legacy.length() - 1) + ",";
        for (String value : List.of("\"fr\"", "\"\"", "\"HI\"")) {
            mvc.perform(post(url).header("Accept-Language", "hi-IN").contentType("application/json")
                            .content(prefix + "\"language\":" + value + "}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("निमंत्रण की भाषा English (en) या हिन्दी (hi) होनी चाहिए।"));
        }

        String hindi = prefix + "\"language\":\"hi\"}";
        doThrow(new IOException("fixture failure")).doCallRealMethod().when(renderer).render(
                any(), anyLong(), anyString(), any(), eq(com.invitemagic.rendering.CardLanguage.HI));
        mvc.perform(post(url).header("Idempotency-Key", key).header("Accept-Language", "en")
                .contentType("application/json").content(hindi)).andExpect(status().isServiceUnavailable());
        mvc.perform(post(url).header("Idempotency-Key", key).header("Accept-Language", "hi")
                .contentType("application/json").content(legacy)).andExpect(status().isConflict());
        var result = mvc.perform(post(url).header("Idempotency-Key", key).header("Accept-Language", "hi")
                        .contentType("application/json").content(hindi))
                .andExpect(status().isCreated()).andReturn();
        long id = json.readTree(result.getResponse().getContentAsByteArray()).get("invitationId").asLong();
        assertEquals("hi", invitations.getInvitation(id).language());
        tx.executeWithoutResult(transaction -> {
            var wedding = invitationRows.findById(id).orElseThrow().getEvent();
            assertEquals("श्री प्रिया & Riya", wedding.getBrideName());
            assertEquals("क्षेत्र <Hall>", wedding.getVenue());
        });
        assertNotNull(ImageIO.read(invitations.getFile(id, "image").toFile()));
        assertEquals(2, row(key).getAttempts());

        for (String english : List.of(legacy, prefix + "\"language\":null}")) {
            var created = mvc.perform(post(url).header("Accept-Language", "hi").contentType("application/json").content(english))
                    .andExpect(status().isCreated()).andReturn();
            long englishId = json.readTree(created.getResponse().getContentAsByteArray()).get("invitationId").asLong();
            assertEquals("en", invitations.getInvitation(englishId).language());
        }
    }

    @Test void successfulReplayAndLostResponseUseOneIdentityAndOneRender() throws Exception {
        String key=UUID.randomUUID().toString();
        var first=invitations.createInvitation(request,key);
        var replay=invitations.createInvitation(request,key);
        assertEquals(first,replay); oneIdentity(); ready(first);
        verify(renderer,times(1)).render(any(),anyLong(),anyString(),any());
        mvc.perform(post("/api/v1/invitations").header("Idempotency-Key",key).contentType("application/json").content(json.writeValueAsString(request)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.invitationId").value(first.invitationId()));
        Long other=customer(); AuthTestInitializer.authenticate(other);
        assertEquals(404,assertThrows(ResponseStatusException.class,()->invitations.getFile(first.invitationId(),"pdf")).getStatusCode().value());
    }

    @Test void normalizedPayloadReplaysButChangedPayloadOrTemplateIs409() throws Exception {
        String key=UUID.randomUUID().toString();
        var first=invitations.createInvitation(request,key);
        var normalized=new CreateInvitationRequest("9876543210","Ignored", "  Ananya & Family  ","Arjun",request.weddingDate(),"Palace","Delhi","ROYAL_GOLD");
        assertEquals(first,invitations.createInvitation(normalized,key));
        for(var changed:List.of(
                new CreateInvitationRequest(null,null,"Different","Arjun",request.weddingDate(),"Palace","Delhi","ROYAL_GOLD"),
                new CreateInvitationRequest(null,null,request.brideName(),"Arjun",request.weddingDate(),"Palace","Delhi","ROYAL_MAROON")))
            assertEquals(409,assertThrows(ResponseStatusException.class,()->invitations.createInvitation(changed,key)).getStatusCode().value());
        oneIdentity(); verify(renderer,times(1)).render(any(),anyLong(),anyString(),any());
    }

    @Test void sameKeyHasIndependentCustomerScope() throws Exception {
        String key=UUID.randomUUID().toString();
        var a=invitations.createInvitation(request,key);
        AuthTestInitializer.authenticate(customer());
        var b=invitations.createInvitation(request,key);
        assertNotEquals(a.invitationId(),b.invitationId());
        ready(b);
    }

    @Test void concurrentReplayIs202AndDoesNotStartAnotherRenderer() throws Exception {
        String key=UUID.randomUUID().toString(); var entered=new CountDownLatch(1); var release=new CountDownLatch(1);
        doAnswer(call->{ entered.countDown(); if(!release.await(5,TimeUnit.SECONDS)) throw new IOException("Test timeout");
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive()); return call.callRealMethod();
        }).when(renderer).render(any(),anyLong(),anyString(),any());
        try(var pool=Executors.newSingleThreadExecutor()) {
            var first=pool.submit(()->{AuthTestInitializer.authenticate(customer); try{return invitations.createInvitation(request,key);}
                finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}});
            Long id;
            try {
                assertTrue(entered.await(4,TimeUnit.SECONDS)); id=row(key).getInvitation().getId();
                mvc.perform(post("/api/v1/invitations").header("Idempotency-Key",key).contentType("application/json").content(json.writeValueAsString(request)))
                        .andExpect(status().isAccepted()).andExpect(header().string("Retry-After","5"))
                        .andExpect(jsonPath("$.invitationId").value(id)).andExpect(jsonPath("$.status").value("PROCESSING"));
                deniedFiles(id);
            } finally {release.countDown();}
            ready(first.get(6,TimeUnit.SECONDS));
        }
        oneIdentity(); verify(renderer,times(1)).render(any(),anyLong(),anyString(),any());
    }

    @Test void simultaneousFirstClaimsAreDatabaseUnique() throws Exception {
        String key=UUID.randomUUID().toString(); var gate=new CyclicBarrier(2);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var calls=new ArrayList<Future<InvitationResponse>>();
            for(int i=0;i<2;i++) calls.add(pool.submit(()->{AuthTestInitializer.authenticate(customer);
                try{gate.await(3,TimeUnit.SECONDS); return invitations.createInvitation(request,key);}
                finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}}));
            var a=calls.getFirst().get(8,TimeUnit.SECONDS); var b=calls.getLast().get(8,TimeUnit.SECONDS);
            assertEquals(a.invitationId(),b.invitationId());
        }
        oneIdentity(); verify(renderer,times(1)).render(any(),anyLong(),anyString(),any());
    }

    @Test void invalidKeysAndLegacyCompatibilityAreExplicit() throws Exception {
        for(String key:List.of("", "not-a-key", "x".repeat(100)))
            mvc.perform(post("/api/v1/invitations").header("Idempotency-Key",key).contentType("application/json").content(json.writeValueAsString(request)))
                    .andExpect(status().isBadRequest());
        assertEquals(0,invitationRows.findByEventCustomerId(customer,org.springframework.data.domain.PageRequest.of(0,10)).getTotalElements());
        var a=invitations.createInvitation(request); var b=invitations.createInvitation(request);
        assertNotEquals(a.invitationId(),b.invitationId(),"Legacy requests have no shared client retry identity");
    }

    @Test void pngThenPdfFailureIsNotDownloadableAndRetryUsesSameIdentity() throws Exception {
        String key=UUID.randomUUID().toString(); var calls=new AtomicInteger();
        doAnswer(call->{ if(calls.getAndIncrement()==0) {
            Path stage=call.getArgument(3); ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",stage.resolve("invitation-"+call.getArgument(1)+".png").toFile());
            throw new IOException("Simulated PDF failure");
        } return call.callRealMethod(); }).when(renderer).render(any(),anyLong(),anyString(),any());
        assertEquals(503,assertThrows(ResponseStatusException.class,()->invitations.createInvitation(request,key)).getStatusCode().value());
        var failed=row(key); assertEquals("FAILED",failed.getState()); Long id=failed.getInvitation().getId(); deniedFiles(id);
        var retried=invitations.createInvitation(request,key); assertEquals(id,retried.invitationId()); ready(retried); oneIdentity();
    }

    @Test void pngFailureAndRepeatedFailuresDoNotCreateNewIdentities() throws Exception {
        String key=UUID.randomUUID().toString(); doThrow(new IOException("Simulated PNG failure")).when(renderer).render(any(),anyLong(),anyString(),any());
        for(int i=0;i<3;i++) assertEquals(503,assertThrows(ResponseStatusException.class,()->invitations.createInvitation(request,key)).getStatusCode().value());
        assertEquals(409,assertThrows(ResponseStatusException.class,()->invitations.createInvitation(request,key)).getStatusCode().value());
        var failed=row(key); assertEquals("FAILED",failed.getState()); deniedFiles(failed.getInvitation().getId()); oneIdentity();
        verify(renderer,times(3)).render(any(),anyLong(),anyString(),any());
    }

    @Test void malformedEmptyAndEscapedFilesCannotBePublished() throws Exception {
        for(String mode:List.of("malformed","empty","outside")) {
            doAnswer(call->{Path stage=call.getArgument(3); Long id=call.getArgument(1);
                Path png=Files.write(stage.resolve("invitation-"+id+".png"),mode.equals("empty")?new byte[0]:new byte[]{1,2,3});
                Path pdf=Files.write(stage.resolve("invitation-"+id+".pdf"),new byte[]{4,5,6});
                if(mode.equals("outside")) png=Files.write(storage.resolve("outside-"+UUID.randomUUID()+".png"),new byte[]{1});
                return new InvitationRenderer.GeneratedFiles(png,pdf);
            }).when(renderer).render(any(),anyLong(),anyString(),any());
            String key=UUID.randomUUID().toString();
            assertThrows(ResponseStatusException.class,()->invitations.createInvitation(request,key));
            deniedFiles(row(key).getInvitation().getId());
        }
    }

    @Test void symlinkedOutputCannotBePublished() throws Exception {
        Path target=Files.write(storage.resolve("symlink-target.png"),new byte[]{1});
        Path link=storage.resolve("link-probe-"+UUID.randomUUID());
        try {Files.createSymbolicLink(link,target);}
        catch(FileSystemException | UnsupportedOperationException unsupported) {Assumptions.abort("OS does not allow unprivileged symbolic links");}
        doAnswer(call->{Path stage=call.getArgument(3); Long id=call.getArgument(1);
            Path png=Files.createSymbolicLink(stage.resolve("invitation-"+id+".png"),target);
            Path pdf=Files.write(stage.resolve("invitation-"+id+".pdf"),new byte[]{1});
            return new InvitationRenderer.GeneratedFiles(png,pdf);
        }).when(renderer).render(any(),anyLong(),anyString(),any());
        String key=UUID.randomUUID().toString(); assertThrows(ResponseStatusException.class,()->invitations.createInvitation(request,key));
        deniedFiles(row(key).getInvitation().getId()); assertTrue(Files.exists(target));
    }

    @Test void staleLeaseTakeoverPreservesInvitationAndFencesOldPublisher() throws Exception {
        String key=UUID.randomUUID().toString(); var old=reserve(key).snapshot();
        now.set(now.get().plusSeconds(31));
        var generated=invitations.createInvitation(request,key); assertEquals(old.invitationId(),generated.invitationId()); ready(generated); oneIdentity();
        assertEquals(409,assertThrows(ResponseStatusException.class,
                ()->transactions.publish(customer,old,Path.of("irrelevant.png"),Path.of("irrelevant.pdf"))).getStatusCode().value());
    }

    @Test void crashAfterReadyMoveRecoversFilesWithoutAnotherRender() throws Exception {
        String key=UUID.randomUUID().toString(); var old=reserve(key).snapshot();
        Path stage=files.stage(old.invitationId(),old.token());
        var pair=renderer.render(GenerationRequest.of(request).renderEvent(),old.invitationId(),request.templateCode(),stage);
        files.validate(old.invitationId(),stage,pair); files.ready(old.invitationId(),old.token(),stage);
        deniedFiles(old.invitationId()); now.set(now.get().plusSeconds(31));
        ready(invitations.createInvitation(request,key));
        verify(renderer,times(1)).render(any(),anyLong(),anyString(),any()); oneIdentity();
    }

    @Test void failureBeforePublicationRetainsReadyFilesAndRetryReconciles() throws Exception {
        String key=UUID.randomUUID().toString(); doThrow(new TransactionSystemException("Simulated commit failure")).when(publisher).publish(any(),any(),any());
        assertEquals(503,assertThrows(ResponseStatusException.class,()->invitations.createInvitation(request,key)).getStatusCode().value());
        var pending=row(key); Long id=pending.getInvitation().getId();
        var retained=files.validateReady(id,pending.getToken()); assertTrue(Files.exists(retained.png())); deniedFiles(id);
        now.set(now.get().plusSeconds(31)); doCallRealMethod().when(publisher).publish(any(),any(),any());
        var generated=invitations.createInvitation(request,key); assertEquals(id,generated.invitationId()); ready(generated);
        verify(renderer,times(1)).render(any(),anyLong(),anyString(),any());
    }

    @Test void lostCommitAcknowledgementReadsDurableSuccessAndKeepsFiles() throws Exception {
        String key=UUID.randomUUID().toString(); doAnswer(call->{call.callRealMethod(); throw new TransactionSystemException("Lost commit acknowledgement");})
                .when(publisher).publish(any(),any(),any());
        var result=invitations.createInvitation(request,key); ready(result);
        assertEquals(result,invitations.createInvitation(request,key)); oneIdentity();
        verify(renderer,times(1)).render(any(),anyLong(),anyString(),any());
    }

    @Test void transactionBCommitFailureRollsBackBothStatesAndRetainsReadyFiles() throws Exception {
        String key=UUID.randomUUID().toString();
        doAnswer(call->{
            var result=call.callRealMethod();
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void beforeCommit(boolean readOnly) { throw new IllegalStateException("Injected commit preparation failure"); }
            });
            return result;
        }).when(transactions).publish(any(),any(),any(),any());
        assertEquals(503,assertThrows(ResponseStatusException.class,()->invitations.createInvitation(request,key)).getStatusCode().value());
        var pending=row(key); assertEquals("PROCESSING",pending.getState());
        Long id=pending.getInvitation().getId(); deniedFiles(id); files.validateReady(id,pending.getToken());
        doCallRealMethod().when(transactions).publish(any(),any(),any(),any());
        now.set(now.get().plusSeconds(31)); ready(invitations.createInvitation(request,key));
        oneIdentity(); verify(renderer,times(1)).render(any(),anyLong(),anyString(),any());
    }

    @Test void processingStateDeniesEvenAccidentallyPopulatedFilePaths() throws Exception {
        String key=UUID.randomUUID().toString(); var claim=reserve(key).snapshot();
        Path stage=files.stage(claim.invitationId(),claim.token());
        var generated=renderer.render(GenerationRequest.of(request).renderEvent(),claim.invitationId(),request.templateCode(),stage);
        tx.executeWithoutResult(s->{var invitation=invitationRows.findWithDetailsById(claim.invitationId()).orElseThrow();
            invitation.setFiles(generated.png().toString(),generated.pdf().toString());});
        deniedFiles(claim.invitationId());
    }

    @Test void unreadableCommitOutcomeKeepsFilesForLaterReplay() throws Exception {
        String key=UUID.randomUUID().toString(); var reads=new AtomicInteger();
        doAnswer(call->{if(reads.incrementAndGet()==2) throw new TransactionSystemException("Read unavailable"); return call.callRealMethod();})
                .when(transactions).inspect(any(),anyString(),anyString());
        doAnswer(call->{call.callRealMethod(); throw new TransactionSystemException("Lost acknowledgement");}).when(publisher).publish(any(),any(),any());
        assertEquals(503,assertThrows(ResponseStatusException.class,()->invitations.createInvitation(request,key)).getStatusCode().value());
        assertEquals("GENERATED",row(key).getState());
        ready(invitations.createInvitation(request,key)); oneIdentity(); verify(renderer,times(1)).render(any(),anyLong(),anyString(),any());
    }

    @Test void dryRunDetectsStaleWorkButNeverDeletesReferencedOrOrphanAssets() throws Exception {
        var generated=invitations.createInvitation(request,UUID.randomUUID().toString());
        Path referenced=invitations.getFile(generated.invitationId(),"image").getParent();
        var oldTime=FileTime.from(now.get().minusSeconds(90000)); Files.setLastModifiedTime(referenced,oldTime);
        Path orphan=Files.createDirectory(storage.resolve("generation-99999999-"+UUID.randomUUID()+".stage")); Files.setLastModifiedTime(orphan,oldTime);
        String key=UUID.randomUUID().toString(); var stale=reserve(key).snapshot(); now.set(now.get().plusSeconds(31));
        var report=reconciler.dryRun(); assertTrue(report.staleOperations().contains(stale.operationId()));
        assertTrue(report.unreferencedDirectoryNames().contains(orphan.getFileName().toString()));
        assertFalse(report.unreferencedDirectoryNames().contains(referenced.getFileName().toString()));
        assertTrue(Files.exists(referenced)); assertTrue(Files.exists(orphan)); assertTrue(report.examined()<=100);
    }
}
