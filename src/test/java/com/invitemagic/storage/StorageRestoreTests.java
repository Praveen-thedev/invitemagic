package com.invitemagic.storage;

import com.invitemagic.*;
import com.invitemagic.auth.*;
import com.invitemagic.auth.dto.*;
import com.invitemagic.customer.Customer;
import com.invitemagic.database.DisposableMysql;
import com.invitemagic.event.WeddingEvent;
import com.invitemagic.guest.*;
import com.invitemagic.invitation.*;
import com.invitemagic.invitation.dto.CreateInvitationRequest;
import com.invitemagic.sharing.InvitationShareService;
import com.invitemagic.template.InvitationTemplateRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import javax.sql.DataSource;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** A real disposable MySQL + filesystem restore, with the original volume taken offline. */
@SpringBootTest
@ContextConfiguration(initializers=AuthTestInitializer.class)
class StorageRestoreTests {
    @TempDir static Path workspace;
    @DynamicPropertySource static void roots(DynamicPropertyRegistry p){p.add("app.storage.location",()->workspace.resolve("original").toString());}
    @Autowired DataSource database; @Autowired AuthService auth; @Autowired UserAccountRepository users;
    @Autowired InvitationService invitations; @Autowired InvitationRepository rows;
    @Autowired InvitationTemplateRepository templates; @Autowired InvitationShareService shares; @Autowired GuestService guests;
    @Autowired EntityManager em; @Autowired PlatformTransactionManager manager; @Autowired WebApplicationContext sourceContext;
    @Autowired tools.jackson.databind.json.JsonMapper json;
    private record Identity(Long user,Long customer,String token){}
    private final List<Identity> identities=new ArrayList<>();
    private TransactionTemplate tx;
    private Identity identity(){
        String login=UUID.randomUUID()+"@restore.test",password=UUID.randomUUID()+"Az9!";
        String phone="8"+String.format("%014d",new java.security.SecureRandom().nextLong(100000000000000L));
        Long id=auth.register(new RegisterRequest(login,password,"Restore fixture",phone)).id();
        var i=new Identity(id,users.findById(id).orElseThrow().getCustomer().getId(),auth.login(new LoginRequest(login,password)).accessToken());identities.add(i);return i;
    }
    private void as(Identity i){SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(new AccountPrincipal(i.user(),i.customer()),null,List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));}
    @AfterEach void clean(){
        SecurityContextHolder.clearContext();if(tx==null)return;
        tx.executeWithoutResult(s->{for(var i:identities){Long id=i.customer();
            em.createNativeQuery("UPDATE wedding_microsites s JOIN invitations i ON i.id=s.invitation_id JOIN wedding_events w ON w.id=i.event_id SET s.active_publication=NULL WHERE w.customer_id=:id").setParameter("id",id).executeUpdate();
            em.createNativeQuery("DELETE p FROM wedding_microsite_publications p JOIN invitations i ON i.id=p.invitation_id JOIN wedding_events w ON w.id=i.event_id WHERE w.customer_id=:id").setParameter("id",id).executeUpdate();
            em.createNativeQuery("DELETE s FROM wedding_microsites s JOIN invitations i ON i.id=s.invitation_id JOIN wedding_events w ON w.id=i.event_id WHERE w.customer_id=:id").setParameter("id",id).executeUpdate();
            em.createNativeQuery("DELETE a FROM cinematic_video_assets a JOIN cinematic_render_jobs j ON j.id=a.job_id WHERE j.owner_customer_id=:id").setParameter("id",id).executeUpdate();
            em.createNativeQuery("DELETE FROM cinematic_render_jobs WHERE owner_customer_id=:id").setParameter("id",id).executeUpdate();
            em.createNativeQuery("DELETE s FROM cinematic_render_snapshots s JOIN invitations i ON i.id=s.invitation_id JOIN wedding_events w ON w.id=i.event_id WHERE w.customer_id=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from InvitationShareLink s where s.invitation.event.customer.id=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from InvitationGuest g where g.invitation.event.customer.id=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from AssetVersion v where v.customerId=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from GenerationOperation g where g.customerId=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from Invitation i where i.event.customer.id=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from WeddingCeremony c where c.wedding.id in (select w.id from WeddingEvent w where w.customer.id=:id)").setParameter("id",id).executeUpdate();
            em.createQuery("delete from WeddingEvent e where e.customer.id=:id").setParameter("id",id).executeUpdate();
            em.createQuery("delete from UserAccount u where u.customer.id=:id").setParameter("id",id).executeUpdate();em.remove(em.getReference(Customer.class,id));
        }});
    }
    @Test void metadataAndAssetsRestoreToANewRootWithAuthorizationAndChecksumsIntact()throws Exception{
        long started=System.nanoTime();tx=new TransactionTemplate(manager);Identity owner=identity(),other=identity();as(owner);
        var generated=invitations.createInvitation(new CreateInvitationRequest(null,null,"Riya","Arjun",LocalDate.of(2099,2,15),"Palace","Delhi","ROYAL_GOLD"),UUID.randomUUID().toString());
        Path original=workspace.resolve("original").toRealPath();
        Path png=Files.write(original.resolve("legacy.png"),TestAssets.oldPng()),pdf=Files.write(original.resolve("legacy.pdf"),TestAssets.oldPdf());
        Long legacy=tx.execute(s->{var event=new WeddingEvent(em.getReference(Customer.class,owner.customer()),"Riya","Arjun",LocalDate.of(2099,2,15),"Legacy palace","Delhi");em.persist(event);
            var row=new Invitation(event,templates.findByTemplateCodeAndActiveTrue("ROYAL_GOLD").orElseThrow());row.setFiles(png.toString(),pdf.toString());em.persist(row);return row.getId();});
        var generic=shares.create(generated.invitationId(),null);
        var guest=guests.create(generated.invitationId(),new GuestDtos.Create("Restore guest",null,null,null,2));
        var personal=shares.createGuest(generated.invitationId(),guest.id(),null);
        var revoked=shares.create(generated.invitationId(),null);shares.revoke(generated.invitationId(),revoked.id());
        var expired=shares.create(generated.invitationId(),null);
        tx.executeWithoutResult(s->em.createQuery("update InvitationShareLink s set s.expiresAt=:past where s.id=:id").setParameter("past",Instant.now().minusSeconds(60)).setParameter("id",expired.id()).executeUpdate());
        var source=MockMvcBuilders.webAppContextSetup(sourceContext).apply(springSecurity()).build();
        String schedule = "/api/v1/invitations/" + generated.invitationId() + "/ceremonies";
        source.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(schedule)
                .header("Authorization", "Bearer " + owner.token()).contentType("application/json")
                .content("{\"scheduleVersion\":0,\"ceremonyType\":\"HALDI\",\"title\":\"Restore fixture\",\"ceremonyDate\":\"2099-02-13\"}"))
                .andExpect(status().isCreated());
        byte[] expectedPng=download(source,generated.invitationId(),"image",owner.token());
        byte[] expectedPdf=download(source,generated.invitationId(),"pdf",owner.token());
        byte[] videoFixture="Synthetic restore transport fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String job=videoFixture(original,generated.invitationId(),owner.customer(),videoFixture);
        String contentUrl="/api/v1/invitations/"+generated.invitationId()+"/cinematic/videos/"+job+"/content";
        String publicSite = "/api/v1/public/weddings/restore-"+UUID.randomUUID().toString().substring(0,8);
        String siteOwner = "/api/v1/invitations/"+generated.invitationId()+"/microsite";
        String slug = publicSite.substring(publicSite.lastIndexOf('/')+1);
        var put = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(siteOwner)
                .header("Authorization","Bearer " + owner.token()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("version",0,"draft",Map.ofEntries(Map.entry("slug",slug),
                        Map.entry("theme","ROYAL_PALACE"),Map.entry("locale","en"),Map.entry("names",true),Map.entry("date",true),
                        Map.entry("ceremonies",List.of()),Map.entry("card",true),Map.entry("videoJob",job),Map.entry("story","Restored story"),
                        Map.entry("venue",false),Map.entry("ceremonyVenues",false),Map.entry("ceremonyDirections",false),Map.entry("rsvp",false)))));
        source.perform(put).andExpect(status().isOk());
        String review=json.readTree(source.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(siteOwner+"/preview")
                .header("Authorization","Bearer " + owner.token())).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray())
                .path("fingerprint").asString();
        String websiteRevision=json.readTree(source.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(siteOwner+"/publish")
                .header("Authorization","Bearer " + owner.token()).header("Idempotency-Key",UUID.randomUUID()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("version",1,"fingerprint",review)))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray()).path("revision").asString();
        String restoreUrl=copyDisposableDatabase();
        Path restored=Files.createDirectory(workspace.resolve("restored"));
        // All paths are test-created children of @TempDir. Never move a computed external root.
        try(var files=Files.walk(original)){
            for(Path file:files.toList()){
                Path destination=restored.resolve(original.relativize(file)).normalize();assertTrue(destination.startsWith(restored));
                if(Files.isDirectory(file))Files.createDirectories(destination);else Files.copy(file,destination);
            }
        }
        Path offline=workspace.resolve("offline-original").toAbsolutePath().normalize();
        assertTrue(original.startsWith(workspace.toRealPath()));assertTrue(offline.startsWith(workspace.toRealPath()));
        Files.move(original,offline);assertFalse(Files.exists(original));SecurityContextHolder.clearContext();
        var app=new SpringApplication(InvitemagicApplication.class);
        try(var restoredContext=app.run("--spring.datasource.url="+restoreUrl,"--spring.datasource.username="+DisposableMysql.user(),"--spring.datasource.password="+DisposableMysql.password(),
                "--spring.datasource.hikari.jdbc-url="+restoreUrl,"--spring.flyway.enabled=false","--spring.sql.init.mode=never",
                "--server.address=127.0.0.1","--server.port=0","--spring.main.banner-mode=off",
                "--app.security.jwt.secret="+AuthTestInitializer.KEY,"--app.storage.location="+restored,
                "--app.assets.root="+restored,"--app.assets.legacy-root="+restored,"--app.assets.legacy-original-root="+original,
                "--app.assets.require-absolute-root=true","--app.assets.require-existing-root=true",
                "--app.assets.cleanup-enabled=false","--app.assets.migration-enabled=false")){
            var restoredMvc=MockMvcBuilders.webAppContextSetup((WebApplicationContext)restoredContext).apply(springSecurity()).build();
            restoredMvc.perform(get(schedule).header("Authorization", "Bearer " + owner.token()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.scheduleVersion").value(1))
                    .andExpect(jsonPath("$.ceremonies[0].title").value("Restore fixture"));
            assertArrayEquals(expectedPng,download(restoredMvc,generated.invitationId(),"image",owner.token()));
            assertArrayEquals(expectedPdf,download(restoredMvc,generated.invitationId(),"pdf",owner.token()));
            restoredMvc.perform(get(contentUrl).header("Authorization","Bearer "+owner.token()))
                    .andExpect(status().isOk()).andExpect(content().bytes(videoFixture));
            restoredMvc.perform(get(contentUrl).header("Authorization","Bearer "+other.token()).header("Range","bytes=0-7"))
                    .andExpect(status().isNotFound());
            restoredMvc.perform(get(publicSite)).andExpect(status().isOk()).andExpect(jsonPath("$.content.story").value("Restored story"));
            restoredMvc.perform(get(publicSite+"/assets/png").param("revision",websiteRevision))
                    .andExpect(status().isOk()).andExpect(content().bytes(expectedPng));
            restoredMvc.perform(get(publicSite+"/assets/video").param("revision",websiteRevision).header("Range","bytes=0-7"))
                    .andExpect(status().isPartialContent()).andExpect(content().bytes(Arrays.copyOf(videoFixture,8)));
            assertArrayEquals(TestAssets.oldPng(),download(restoredMvc,legacy,"image",owner.token()));
            assertArrayEquals(TestAssets.oldPdf(),download(restoredMvc,legacy,"pdf",owner.token()));
            restoredMvc.perform(get("/api/v1/invitations/"+generated.invitationId()+"/image").header("Authorization","Bearer "+other.token())).andExpect(status().isNotFound());
            restoredMvc.perform(get("/api/v1/public/invitations/"+generic.token()+"/image")).andExpect(status().isOk()).andExpect(content().bytes(expectedPng));
            restoredMvc.perform(get("/api/v1/public/guests/"+personal.token()+"/pdf")).andExpect(status().isOk()).andExpect(content().bytes(expectedPdf));
            for(String token:List.of(revoked.token(),expired.token()))restoredMvc.perform(get("/api/v1/public/invitations/"+token+"/image")).andExpect(status().isNotFound());
            var inventory=restoredContext.getBean(StorageInventory.class).scan(0,"");
            assertTrue(inventory.references().stream().filter(r->r.invitation().equals(generated.invitationId())||r.invitation().equals(legacy)).allMatch(r->r.classification().equals("MIGRATED_VALID")||r.classification().equals("LEGACY_VALID")));
            String key=restoredContext.getBean(InvitationRepository.class).findById(generated.invitationId()).orElseThrow().getPngKey();
            String version=AssetKey.parse(key).version();
            Path ready=restored.resolve("generation-"+generated.invitationId()+"-"+version+".ready");
            assertTrue(restoredContext.getBean(com.invitemagic.invitation.generation.GenerationReconciliationReader.class)
                    .referenced(generated.invitationId(),version,ready.resolve("invitation-"+generated.invitationId()+".png").toString(),ready.resolve("invitation-"+generated.invitationId()+".pdf").toString()),"Relocated ready evidence remains held by its stable UUID");
            assertFalse(restoredContext.getBean(AssetStorageProperties.class).cleanupEnabled());
        }
        System.out.println("RESTORE_DRILL_PASS elapsedSeconds="+(System.nanoTime()-started)/1_000_000_000.0+" privatePngPdf=verified legacyPngPdf=verified genericGuest=verified revokedExpiredOwnerIsolation=verified videoTransport=verified websiteSnapshotAndMedia=verified originalVolume=offline");
    }

    private String videoFixture(Path root,long invitation,long owner,byte[] bytes)throws Exception {
        String snapshot=UUID.randomUUID().toString(),job=UUID.randomUUID().toString(),key=UUID.randomUUID().toString();
        var jdbc=new org.springframework.jdbc.core.JdbcTemplate(database);
        String digest=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        Files.write(Files.createDirectories(root.resolve("videos")).resolve(key+".mp4"),bytes);
        jdbc.update("""
                INSERT INTO cinematic_render_snapshots (id,invitation_id,schema_version,template_code,template_version,
                    template_digest,engine_revision,payload,payload_digest)
                VALUES (?,?,1,'ROYAL_PALACE_01',1,?,'restore-fixture','{}',?)
                """,snapshot,invitation,"a".repeat(64),"b".repeat(64));
        jdbc.update("""
                INSERT INTO cinematic_render_jobs (id,invitation_id,owner_customer_id,snapshot_id,idempotency_key,
                    request_hash,status,phase,progress,attempts,finished_at)
                VALUES (?,?,?,?,'restore-fixture',?,'COMPLETED','DONE',100,1,UTC_TIMESTAMP(6))
                """,job,invitation,owner,snapshot,"c".repeat(64));
        jdbc.update("""
                INSERT INTO cinematic_video_assets (job_id,storage_key,byte_count,sha256,duration_ms,frame_count,
                    width,height,fps,video_codec) VALUES (?,?,?,?,1000,30,1080,1920,30,'h264')
                """,job,key,bytes.length,digest);
        return job;
    }
    private byte[] download(MockMvc mvc,Long id,String kind,String token)throws Exception{
        return mvc.perform(get("/api/v1/invitations/"+id+"/"+kind).header("Authorization","Bearer "+token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
    }
    private String copyDisposableDatabase()throws Exception{
        List<String> tables=new ArrayList<>(List.of("customers","wedding_events","templates","invitations","user_accounts","invitation_guests","invitation_share_links","invitation_rsvp_settings","invitation_rsvps","invitation_generation_operations","invitation_asset_versions","asset_maintenance_audit","invitation_messages","wedding_ceremonies","cinematic_video_admission","cinematic_render_snapshots","cinematic_render_jobs","cinematic_video_assets"));
        tables.addAll(List.of("wedding_microsites","wedding_microsite_publications"));
        try(Connection source=database.getConnection()){
            String schema=source.getCatalog();
            DisposableMysql.verify(source);
            try(var q=source.createStatement();var r=q.executeQuery("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='flyway_schema_history'")){
                r.next();if(r.getInt(1)>0)tables.add("flyway_schema_history");
            }
            String restoredUrl = DisposableMysql.create("restore");
            try (Connection destination = DisposableMysql.open(restoredUrl)) {
                try(var ddl=destination.createStatement()){
                // MySQL logical restore imports mutually referencing draft and publication rows from one checkpoint.
                ddl.execute("SET SESSION FOREIGN_KEY_CHECKS=0");
                for(String table:tables){try(var q=source.createStatement();var definition=q.executeQuery("SHOW CREATE TABLE `"+schema+"`.`"+table+"`")){assertTrue(definition.next());ddl.execute(definition.getString(2));}}
                source.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);source.setAutoCommit(false);destination.setAutoCommit(false);
                // Fixture writes are quiesced; one repeatable-read checkpoint covers every metadata table.
                for(String table:tables){
                    try(var q=source.createStatement();var data=q.executeQuery("SELECT * FROM `"+schema+"`.`"+table+"`")){
                        int columns=data.getMetaData().getColumnCount(),count=0;
                        String placeholders=String.join(",",Collections.nCopies(columns,"?"));
                        try(var insert=destination.prepareStatement("INSERT INTO `"+table+"` VALUES ("+placeholders+")")){
                            while(data.next()){for(int i=1;i<=columns;i++)insert.setObject(i,data.getObject(i));insert.executeUpdate();count++;}
                        }
                        try(var verify=ddl.executeQuery("SELECT COUNT(*) FROM `"+table+"`")){assertTrue(verify.next());assertEquals(count,verify.getInt(1));}
                    }
                }
                destination.commit();source.commit();ddl.execute("SET SESSION FOREIGN_KEY_CHECKS=1");}
            }
            return restoredUrl;
        }
    }
}
