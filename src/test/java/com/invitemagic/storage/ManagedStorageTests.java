package com.invitemagic.storage;

import com.invitemagic.*;
import com.invitemagic.auth.*;
import com.invitemagic.auth.dto.*;
import com.invitemagic.customer.Customer;
import com.invitemagic.event.WeddingEvent;
import com.invitemagic.invitation.*;
import com.invitemagic.invitation.dto.*;
import com.invitemagic.invitation.generation.*;
import com.invitemagic.guest.*;
import com.invitemagic.sharing.InvitationShareService;
import com.invitemagic.template.InvitationTemplateRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"app.assets.cleanup-enabled=true","app.assets.migration-enabled=true","app.assets.retention-seconds=0","app.generation.lease-seconds=30"})
@ContextConfiguration(initializers=AuthTestInitializer.class)
class ManagedStorageTests {
    @TempDir static Path root;
    @DynamicPropertySource static void roots(DynamicPropertyRegistry p){p.add("app.storage.location",()->root.toString());}
    @Autowired AuthService auth;@Autowired UserAccountRepository users;
    @Autowired InvitationService invitations;@Autowired InvitationEditingService editing;@Autowired InvitationRepository rows;
    @Autowired InvitationTemplateRepository templates;@Autowired InvitationShareService shares;@Autowired GuestService guests;
    @Autowired AssetPublication publication;@Autowired AssetCatalog catalog;@Autowired AssetVersionRepository versions;
    @Autowired StorageMigration migration;@Autowired StorageInventory inventory;@Autowired StorageRetention retention;
    @Autowired GenerationOperationRepository operations;@Autowired GenerationTransactions generation;
    @Autowired AssetMaintenanceAuditRepository audit;@Autowired AssetStorageProperties policy;
    @Autowired EntityManager em;@Autowired PlatformTransactionManager manager;@Autowired WebApplicationContext context;
    @MockitoSpyBean LocalAssetStore store;
    @MockitoSpyBean StorageMigrationTransactions migrationCommit;
    @Autowired AssetRetentionTransactions retirement;
    private record Identity(Long user,Long customer,String token){}
    private final List<Identity> identities=new ArrayList<>();private Identity owner;private MockMvc mvc;private TransactionTemplate tx;
    private final CreateInvitationRequest request=new CreateInvitationRequest(null,null,"Riya","Arjun",LocalDate.of(2099,2,15),"Palace","Delhi","ROYAL_GOLD");
    @BeforeEach void start(){
        tx=new TransactionTemplate(manager);owner=identity();asOwner();mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }
    private Identity identity(){
        String login=UUID.randomUUID()+"@example.test",password=UUID.randomUUID()+"Az9!";
        String phone="9"+String.format("%014d",new java.security.SecureRandom().nextLong(100000000000000L));
        Long id=auth.register(new RegisterRequest(login,password,"Storage test",phone)).id();
        var identity=new Identity(id,users.findById(id).orElseThrow().getCustomer().getId(),auth.login(new LoginRequest(login,password)).accessToken());identities.add(identity);return identity;
    }
    private void asOwner(){SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(new AccountPrincipal(owner.user(),owner.customer()),null,List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));}
    @AfterEach void clean(){
        SecurityContextHolder.clearContext();tx.executeWithoutResult(s->{for(var identity:identities){Long id=identity.customer();
            em.createQuery("delete from InvitationRsvp r where r.invitation.event.customer.id=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from RsvpSettings r where r.invitationId in (select i.id from Invitation i where i.event.customer.id=:id)").setParameter("id",id).executeUpdate();
            em.createQuery("delete from InvitationShareLink s where s.invitation.event.customer.id=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from InvitationGuest g where g.invitation.event.customer.id=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from AssetVersion v where v.customerId=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from GenerationOperation g where g.customerId=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from Invitation i where i.event.customer.id=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from WeddingEvent e where e.customer.id=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from UserAccount u where u.customer.id=:id").setParameter("id",id).executeUpdate();
            em.remove(em.getReference(Customer.class,id));
        }});
    }
    private InvitationResponse create()throws Exception{asOwner();return invitations.createInvitation(request,UUID.randomUUID().toString());}
    private StorageInvitationSnapshot snapshot(Long id){return tx.execute(s->StorageInvitationSnapshot.of(rows.findWithDetailsById(id).orElseThrow()));}
    private StoredAssetPair pair(String version)throws Exception{return new StoredAssetPair(version,store.stat(AssetKey.of(version,AssetKind.PNG)),store.stat(AssetKey.of(version,AssetKind.PDF)));}
    private String edit(Long id)throws Exception{asOwner();var change=new UpdateInvitationRequest();change.setVenue("Different venue");editing.update(id,change);return AssetKey.parse(snapshot(id).pngKey()).version();}
    private Long legacy()throws Exception{
        Path png=Files.write(root.resolve(UUID.randomUUID()+".png"),TestAssets.oldPng()),pdf=Files.write(root.resolve(UUID.randomUUID()+".pdf"),TestAssets.oldPdf());
        return tx.execute(s->{var event=new WeddingEvent(em.getReference(Customer.class,owner.customer()),"Riya","Arjun",request.weddingDate(),"Legacy palace","Delhi");em.persist(event);
            var invitation=new Invitation(event,templates.findByTemplateCodeAndActiveTrue("ROYAL_GOLD").orElseThrow());invitation.setFiles(png.toString(),pdf.toString());em.persist(invitation);return invitation.getId();});
    }
    private byte[] download(Long id,String token)throws Exception{return mvc.perform(get("/api/v1/invitations/"+id+"/image").header("Authorization","Bearer "+token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();}

    @Test void stableKeysServePrivateGenericAndGuestRoutesAcrossEditingAndRevocation()throws Exception{
        var created=create();var before=snapshot(created.invitationId());assertNull(before.pngPath());assertNull(before.pdfPath());
        assertTrue(before.pngKey().matches("invitations/[0-9a-f-]{36}/card.png"));byte[] png=download(created.invitationId(),owner.token());
        asOwner();var generic=shares.create(created.invitationId(),null);var guest=guests.create(created.invitationId(),new GuestDtos.Create("Guest",null,null,null,2));var personal=shares.createGuest(created.invitationId(),guest.id(),null);
        mvc.perform(get("/api/v1/public/invitations/"+generic.token()+"/image")).andExpect(status().isOk()).andExpect(content().bytes(png));
        mvc.perform(get("/api/v1/public/guests/"+personal.token()+"/image")).andExpect(status().isOk()).andExpect(content().bytes(png));
        var other=identity();mvc.perform(get("/api/v1/invitations/"+created.invitationId()+"/pdf").header("Authorization","Bearer "+other.token())).andExpect(status().isNotFound());
        edit(created.invitationId());var after=snapshot(created.invitationId());assertNotEquals(before.pngKey(),after.pngKey());assertTrue(store.exists(before.pngKey()));
        byte[] changed=download(created.invitationId(),owner.token());assertFalse(Arrays.equals(png,changed));
        mvc.perform(get("/api/v1/public/invitations/"+generic.token()+"/image")).andExpect(status().isOk()).andExpect(content().bytes(changed));
        mvc.perform(get("/api/v1/invitations/"+created.invitationId()).header("Authorization","Bearer "+owner.token())).andExpect(jsonPath("$.pngKey").doesNotExist());
        asOwner();shares.revoke(created.invitationId(),generic.id());guests.delete(created.invitationId(),guest.id());
        mvc.perform(get("/api/v1/public/invitations/"+generic.token()+"/image")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/public/guests/"+personal.token()+"/image")).andExpect(status().isNotFound());
    }

    @Test void legacyDryRunAndBackfillAreNonDestructiveIdempotentAndCoexistWithNewAssets()throws Exception{
        Long id=legacy();var old=snapshot(id);var generated=create();long before=versions.count();long filesBefore;try(var all=Files.walk(root)){filesBefore=all.count();}
        assertEquals("COPY_AND_GUARDED_BACKFILL",migration.dryRun(id).result());assertEquals(before,versions.count());
        try(var all=Files.walk(root)){assertEquals(filesBefore,all.count());}
        assertArrayEquals(TestAssets.oldPng(),download(id,owner.token()));
        var copied=migration.apply(id,"TEST_APPROVAL_4");assertEquals("MIGRATED_ORIGINALS_RETAINED",copied.result());
        assertEquals(old.pngPath(),snapshot(id).pngPath());assertEquals(old.pdfPath(),snapshot(id).pdfPath());assertTrue(Files.exists(Path.of(old.pngPath())));
        assertArrayEquals(TestAssets.oldPng(),download(id,owner.token()));assertTrue(download(generated.invitationId(),owner.token()).length>0);
        assertEquals("ALREADY_MIGRATED_VALID",migration.apply(id,"TEST_APPROVAL_4").result());assertEquals(before+1,versions.count());
    }

    @Test void interruptedBackfillResumesWithoutOverwritingCopiedBytes()throws Exception{
        Long id=legacy();String version=migration.dryRun(id).version();
        doThrow(new IllegalStateException("Interrupted before DB backfill")).when(migrationCommit).commit(any(),any(),anyString());
        assertThrows(IllegalStateException.class,()->migration.apply(id,"TEST_APPROVAL_4"));assertNull(snapshot(id).pngKey());var copied=store.stat(AssetKey.of(version,AssetKind.PNG));
        doCallRealMethod().when(migrationCommit).commit(any(),any(),anyString());
        migration.apply(id,"TEST_APPROVAL_4");assertEquals(copied,store.stat(snapshot(id).pngKey()));assertEquals(version,AssetKey.parse(snapshot(id).pngKey()).version());
        assertArrayEquals(TestAssets.oldPng(),download(id,owner.token()));
    }

    @Test void cleanupPinsInFlightDownloadsAndRejectsResurrectionOfTombstones()throws Exception{
        var created=create();String old=AssetKey.parse(snapshot(created.invitationId()).pngKey()).version();var oldPair=pair(old);
        byte[] expected=Files.readAllBytes(store.root().resolve(oldPair.png().key()));long auditBefore=audit.count();
        try(var open=store.open(oldPair.png().key())){
            edit(created.invitationId());assertTrue(retirement.inspect(old).candidate());
            assertEquals(List.of("IN_FLIGHT_HOLD"),retention.apply(List.of(old),"TEST_APPROVAL_4"));assertArrayEquals(expected,open.readAllBytes());
            assertThrows(ResponseStatusException.class,()->tx.executeWithoutResult(s->catalog.publish(rows.findOwnedForUpdate(created.invitationId(),owner.customer()).orElseThrow(),oldPair)));
        }
        assertEquals(List.of("DELETED"),retention.apply(List.of(old),"TEST_APPROVAL_4"));
        assertFalse(store.exists(oldPair.png().key()));assertTrue(audit.count()>auditBefore);assertTrue(download(created.invitationId(),owner.token()).length>0);
    }

    @Test void cleanupRechecksStalePlansAfterAReferenceIsRepublished()throws Exception{
        var created=create();String old=AssetKey.parse(snapshot(created.invitationId()).pngKey()).version();var oldPair=pair(old);edit(created.invitationId());assertTrue(retirement.inspect(old).candidate());
        tx.executeWithoutResult(s->catalog.publish(rows.findOwnedForUpdate(created.invitationId(),owner.customer()).orElseThrow(),oldPair));
        assertEquals(List.of("REFERENCED"),retention.apply(List.of(old),"TEST_APPROVAL_4"));assertTrue(store.exists(oldPair.png().key()));
    }

    @Test void concurrentDeletionClaimFencesAnAttemptToPublishItsVersion()throws Exception{
        var created=create();String old=AssetKey.parse(snapshot(created.invitationId()).pngKey()).version();var oldPair=pair(old);edit(created.invitationId());
        var claimed=new CountDownLatch(1);var release=new CountDownLatch(1);
        // Block file deletion after the transactional claim has committed.
        doAnswer(call -> {
            claimed.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Test timeout");
            return call.callRealMethod();
        }).when(store).deleteVersion(old);
        try(var pool=Executors.newSingleThreadExecutor()){
            var deletion=pool.submit(()->retention.apply(List.of(old),"TEST_APPROVAL_4"));
            try {
                assertTrue(claimed.await(5, TimeUnit.SECONDS));
                assertEquals("DELETING", versions.findById(old).orElseThrow().getState());
                assertThrows(ResponseStatusException.class, () -> tx.executeWithoutResult(s ->
                        catalog.publish(rows.findOwnedForUpdate(created.invitationId(), owner.customer()).orElseThrow(), oldPair)));
            } finally {
                release.countDown();
            }
            assertEquals(List.of("DELETED"), deletion.get(5, TimeUnit.SECONDS));
        }
        assertTrue(download(created.invitationId(),owner.token()).length>0);
    }

    @Test void pendingAmbiguousUnmanagedAndReferencedVersionsAreHeld()throws Exception{
        var created=create();String current=AssetKey.parse(snapshot(created.invitationId()).pngKey()).version();
        assertEquals(List.of("REFERENCED"),retention.apply(List.of(current),"TEST_APPROVAL_4"));
        String pending=UUID.randomUUID().toString();Path png=Files.write(root.resolve("pending.png"),TestAssets.oldPng()),pdf=Files.write(root.resolve("pending.pdf"),TestAssets.oldPdf());
        publication.prepare(created.invitationId(),owner.customer(),null,pending,png,pdf);
        assertEquals(List.of("PREPARING_HOLD"),retention.apply(List.of(pending),"TEST_APPROVAL_4"));
        String unknown=UUID.randomUUID().toString();store.putImmutable(AssetKey.of(unknown,AssetKind.PNG),png,AssetKind.PNG);
        assertEquals(List.of("UNKNOWN_UNMANAGED_HOLD"),retention.apply(List.of(unknown),"TEST_APPROVAL_4"));assertTrue(store.exists(AssetKey.of(unknown,AssetKind.PNG)));
        var report=inventory.scan(0,"");assertTrue(report.looseObjects().stream().anyMatch(s->s.contains(unknown)));
    }

    @Test void corruptReferencedContentIsAlertedAndNeverDeletedByRetention()throws Exception{
        var created=create();var row=snapshot(created.invitationId());String version=AssetKey.parse(row.pngKey()).version();
        Files.write(store.root().resolve(row.pngKey()),new byte[]{1,2,3});
        var report=inventory.scan(0,"");assertTrue(report.references().stream().anyMatch(r->r.invitation().equals(row.id())&&r.classification().equals("INVALID_OR_CORRUPT")));
        assertEquals(List.of("REFERENCED"),retention.apply(List.of(version),"TEST_APPROVAL_4"));
        mvc.perform(get("/api/v1/invitations/"+row.id()+"/image").header("Authorization","Bearer "+owner.token())).andExpect(status().isNotFound());
        assertArrayEquals(new byte[]{1,2,3},Files.readAllBytes(store.root().resolve(row.pngKey())));
    }

    @Test void storageFailureDoesNotPublishHalfAPairAndSameKeyRecovers()throws Exception{
        String key=UUID.randomUUID().toString();var failed=new AtomicBoolean();
        doAnswer(call->{if(call.getArgument(2)==AssetKind.PDF&&failed.compareAndSet(false,true))throw new IOException("Simulated storage outage");return call.callRealMethod();}).when(store).putImmutable(anyString(),any(),any());
        assertEquals(503,assertThrows(ResponseStatusException.class,()->invitations.createInvitation(request,key)).getStatusCode().value());
        var op=operations.findByCustomerIdAndKeyHash(owner.customer(),GenerationRequest.keyHash(key,false)).orElseThrow();Long id=op.getInvitation().getId();
        assertEquals("PROCESSING",op.getState());assertNull(snapshot(id).pngKey());
        var hold=versions.findAll().stream().filter(v->Objects.equals(v.getGenerationOperationId(),op.getId())).findFirst().orElseThrow();assertEquals("PENDING_OR_AMBIGUOUS",retirement.inspect(hold.getId()).reason());
        tx.executeWithoutResult(s->em.createQuery("update GenerationOperation g set g.leaseUntil=:past where g.id=:id").setParameter("past",Instant.now().minusSeconds(1)).setParameter("id",op.getId()).executeUpdate());
        asOwner();assertEquals(id,invitations.createInvitation(request,key).invitationId());assertTrue(download(id,owner.token()).length>0);
    }

    @Test void graceAndDryRunHoldRecentVersionsWithoutMutatingFilesOrAudit()throws Exception{
        var created=create();String old=AssetKey.parse(snapshot(created.invitationId()).pngKey()).version();edit(created.invitationId());
        var grace=new AssetStorageProperties("local",root.toString(),root.toString(),null,true,false,20971520,10000000,0,3600,100,5000,5,false,false);
        var decisions=new AssetRetentionTransactions(versions,catalog,operations,audit,grace,Clock.systemUTC());
        assertEquals("RETENTION_GRACE",decisions.inspect(old).reason());
        long auditCount=audit.count(),fileCount;try(var files=Files.walk(root)){fileCount=files.count();}
        assertFalse(retention.dryRun("").decisions().isEmpty());assertEquals(auditCount,audit.count());
        try(var files=Files.walk(root)){assertEquals(fileCount,files.count());}
        var disabled=new StorageRetention(versions,decisions,store,grace,new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
        assertThrows(IllegalStateException.class,()->disabled.apply(List.of(old),"TEST_APPROVAL_4"));assertTrue(store.exists(AssetKey.of(old,AssetKind.PNG)));
    }

    @Test void quotaReservationsRejectNewWritesWithoutAffectingLegacyDownloads()throws Exception{
        Long id=legacy();
        var quota=new AssetStorageProperties("local",root.toString(),root.toString(),null,true,false,20971520,10000000,1,3600,100,5000,5,false,false);
        var limited=new AssetCatalog(versions,rows,quota,Clock.systemUTC());
        org.springframework.test.util.ReflectionTestUtils.setField(limited,"em",em);
        long count=versions.count();
        assertEquals(409,assertThrows(ResponseStatusException.class,()->tx.executeWithoutResult(s->limited.prepare(UUID.randomUUID().toString(),id,owner.customer(),null,2,null))).getStatusCode().value());
        assertEquals(count,versions.count());assertArrayEquals(TestAssets.oldPng(),download(id,owner.token()));
    }
}
