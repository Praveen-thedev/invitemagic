package com.invitemagic.cinematic;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.auth.AuthService;
import com.invitemagic.auth.UserAccountRepository;
import com.invitemagic.auth.dto.LoginRequest;
import com.invitemagic.auth.dto.RegisterRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static com.invitemagic.cinematic.VideoDtos.*;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"app.video.queue-limit=2","app.video.heartbeat-seconds=1","app.video.lease-seconds=5"})
@ContextConfiguration(initializers=AuthTestInitializer.class)
class VideoDurabilityTests {
    @TempDir static Path assets;
    @DynamicPropertySource static void storage(DynamicPropertyRegistry registry) {
        registry.add("app.assets.root",assets::toString);
        registry.add("app.storage.location",assets::toString);
    }
    @Autowired WebApplicationContext context;
    @Autowired AuthService auth;
    @Autowired UserAccountRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired VideoLeases leases;
    @Autowired VideoDisk disk;
    @Autowired VideoWorker worker;
    @Autowired VideoSnapshotCodec codec;
    @MockitoBean VideoTools tools;
    @MockitoBean VideoEncoder encoder;
    private MockMvc mvc;
    private Actor owner;
    private Actor other;
    private String invitation;
    private record Actor(long customer,String token) {}

    @BeforeEach void create() throws Exception {
        when(tools.available()).thenReturn(true);
        mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        owner=actor();
        invitation=invitation(owner);
    }

    @AfterEach void cleanup() {
        worker.stop();
        for(Actor actor:new Actor[]{owner,other}) {
            if(actor==null) continue;
            for(String sql:List.of(
                    "DELETE a FROM cinematic_video_assets a JOIN cinematic_render_jobs j ON j.id=a.job_id WHERE j.owner_customer_id=?",
                    "DELETE FROM cinematic_render_jobs WHERE owner_customer_id=?",
                    "DELETE s FROM cinematic_render_snapshots s JOIN invitations i ON s.invitation_id=i.id JOIN wedding_events w ON i.event_id=w.id WHERE w.customer_id=?",
                    "DELETE m FROM invitation_messages m JOIN invitations i ON m.invitation_id=i.id JOIN wedding_events w ON i.event_id=w.id WHERE w.customer_id=?",
                    "DELETE FROM invitation_asset_versions WHERE customer_id=?",
                    "DELETE FROM invitation_generation_operations WHERE customer_id=?",
                    "DELETE i FROM invitations i JOIN wedding_events w ON i.event_id=w.id WHERE w.customer_id=?",
                    "DELETE FROM wedding_events WHERE customer_id=?","DELETE FROM user_accounts WHERE customer_id=?",
                    "DELETE FROM customers WHERE id=?")) jdbc.update(sql,actor.customer());
        }
    }

    @Test void duplicateAndQuotaAdmissionAreAtomicAcrossConnections() throws Exception {
        var body=body(owner,invitation);
        var gate=new CountDownLatch(1);
        String first;
        try(var pool=Executors.newFixedThreadPool(4)) {
            var submissions=new java.util.ArrayList<java.util.concurrent.Future<String>>();
            for(int i=0;i<4;i++) submissions.add(pool.submit(()->{
                gate.await();
                return accepted(owner,invitation,"same-key",body);
            }));
            gate.countDown();
            first=submissions.getFirst().get(15,TimeUnit.SECONDS);
            for(var response:submissions) assertEquals(first,response.get(15,TimeUnit.SECONDS));
        }
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM cinematic_render_jobs WHERE owner_customer_id=?",Integer.class,owner.customer()));
        other=actor();
        String outside=invitation(other);
        var otherBody=body(other,outside);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var left=pool.submit(()->statusOf(submit(owner,invitation,"other-1",body)));
            var right=pool.submit(()->statusOf(submit(other,outside,"other-2",otherBody)));
            var statuses=List.of(left.get(15,TimeUnit.SECONDS),right.get(15,TimeUnit.SECONDS));
            assertTrue(statuses.containsAll(List.of(202,429)),statuses.toString());
        }
        submit(owner,invitation,"full",body).andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After","15"));
        send(get(invitation+"/cinematic/videos/"+first),other,null).andExpect(status().isNotFound());
        mvc.perform(get(invitation+"/cinematic/videos/"+first+"/content")).andExpect(status().isUnauthorized());
        when(tools.available()).thenReturn(false);
        assertEquals(first,accepted(owner,invitation,"same-key",body));
        send(post(invitation+"/cinematic/videos/"+first+"/cancel"),owner,null).andExpect(status().isOk());
        submit(owner,invitation,"unavailable",body).andExpect(status().isServiceUnavailable());
    }

    @Test void immutableSnapshotDuplicateAndStaleFingerprintAfterCardEdit() throws Exception {
        var body=body(owner,invitation);
        String id=accepted(owner,invitation,"fixed",body);
        byte[] original=send(get(invitation+"/image"),owner,null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        byte[] pdf=send(get(invitation+"/pdf"),owner,null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertArrayEquals(original,send(get(invitation+"/image"),owner,null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());
        assertArrayEquals(pdf,send(get(invitation+"/pdf"),owner,null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());
        send(patch(invitation),owner,Map.of("brideName","Changed","venue","Other Palace")).andExpect(status().isOk());
        assertEquals(id,accepted(owner,invitation,"fixed",body));
        submit(owner,invitation,"new",body).andExpect(status().isConflict());
        submit(owner,invitation,"fixed",new Submit(body.options(),body.snapshotFingerprint(),"PALACE_DUSK_V1"))
                .andExpect(status().isConflict());
        var claim=leases.claim(UUID.randomUUID().toString()).orElseThrow();
        var payload=leases.snapshot(claim);
        var snapshot=codec.decode(payload.json(),payload.digest());
        assertTrue(snapshot.scenes().stream().anyMatch(scene->scene.text().containsValue("अनाया")));
        assertFalse(payload.json().contains("Other Palace"));
        assertFalse(payload.json().contains("snapshotFingerprint"));
        assertEquals(payload,leases.snapshot(claim));
    }

    @Test void competingClaimsExpireAndFencePublicationWithRollbackAndPrivateRanges() throws Exception {
        String id=accepted(owner,invitation,"render",body(owner,invitation));
        VideoLeases.Claim first;
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->leases.claim(UUID.randomUUID().toString()));
            var b=pool.submit(()->leases.claim(UUID.randomUUID().toString()));
            var list=List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS));
            assertEquals(1,list.stream().filter(java.util.Optional::isPresent).count());
            first=list.stream().flatMap(java.util.Optional::stream).findFirst().orElseThrow();
        }
        assertTrue(leases.progress(first,Phase.ENCODING,66));
        assertTrue(leases.progress(first,Phase.ENCODING,25));
        send(get(invitation+"/cinematic/videos/"+id),owner,null).andExpect(jsonPath("$.progress").value(66));
        jdbc.update("UPDATE cinematic_render_jobs SET lease_until=TIMESTAMPADD(SECOND,-1,UTC_TIMESTAMP(6)) WHERE id=?",id);
        leases.claim(UUID.randomUUID().toString());
        jdbc.update("UPDATE cinematic_render_jobs SET next_attempt_at=UTC_TIMESTAMP(6) WHERE id=?",id);
        var next=leases.claim(UUID.randomUUID().toString()).orElseThrow();
        assertEquals(first.fence()+1,next.fence());
        assertNotEquals(first.key(),next.key());
        byte[] bytes=fixture();
        var meta=metadata(bytes);
        assertFalse(leases.heartbeat(first));
        assertFalse(leases.complete(first,meta));
        assertFalse(leases.fail(first,VideoFailure.retry(Failure.ENCODER_FAILED)));
        var violation=assertThrows(org.springframework.dao.DataAccessException.class,()->leases.complete(next,
                new Metadata(bytes.length,meta.sha256(),1000,30,111,1920,30,"h264",null)));
        assertEquals(3819,((java.sql.SQLException)violation.getMostSpecificCause()).getErrorCode());
        assertTrue(leases.heartbeat(next));

        var attempt=disk.createAttempt(next.key());
        Files.write(attempt.resolve(VideoDisk.OUTPUT),bytes);
        disk.publish(next.key(),attempt,meta);
        assertTrue(leases.complete(next,meta));
        disk.cleanup(next.key(),false);
        String endpoint=invitation+"/cinematic/videos/"+id;
        send(get(endpoint+"/content").header("Range","bytes=3-8"),owner,null).andExpect(status().isPartialContent())
                .andExpect(header().string("Accept-Ranges","bytes"))
                .andExpect(header().string("Content-Range","bytes 3-8/"+bytes.length))
                .andExpect(header().string("Cache-Control",containsString("no-store")))
                .andExpect(content().bytes(java.util.Arrays.copyOfRange(bytes,3,9)));
        send(head(endpoint+"/content"),owner,null).andExpect(status().isOk())
                .andExpect(header().string("Content-Length",Integer.toString(bytes.length))).andExpect(content().bytes(new byte[0]));
        send(get(endpoint+"/download"),owner,null).andExpect(status().isOk()).andExpect(content().bytes(bytes))
                .andExpect(header().string("Content-Disposition",containsString("attachment")));
        send(get(endpoint+"/content").header("Range","bytes=1-2,3-4"),owner,null).andExpect(status().isRequestedRangeNotSatisfiable());
        other=actor();
        send(head(endpoint+"/download").header("Range","bytes=0-9"),other,null).andExpect(status().isNotFound());
        send(post(endpoint+"/cancel"),owner,null).andExpect(status().isConflict());
    }

    @Test void fakeEncoderStopsCooperativelyAndClearsItsPrivateWork() throws Exception {
        var reached=new CountDownLatch(1);
        when(encoder.encode(any(),any(),any())).thenAnswer(call->{
            Path dir=call.getArgument(1);
            VideoEncoder.Control control=call.getArgument(2);
            Files.write(dir.resolve("partial.png"),fixture());
            control.update(Phase.ENCODING,36);
            reached.countDown();
            for(int i=0;i<60;i++) {
                Thread.sleep(100);
                control.check();
            }
            throw new AssertionError("Cancellation did not reach the worker");
        });
        String id=accepted(owner,invitation,"cancel",body(owner,invitation));
        worker.start();
        assertTrue(reached.await(8,TimeUnit.SECONDS));
        String endpoint=invitation+"/cinematic/videos/"+id;
        send(post(endpoint+"/cancel"),owner,null).andExpect(status().isOk()).andExpect(jsonPath("$.cancelRequested").value(true));
        for(int attempt=0;attempt<60;attempt++) {
            if("CANCELLED".equals(read(send(get(endpoint),owner,null)).path("status").asText())) break;
            Thread.sleep(100);
        }
        send(post(endpoint+"/cancel"),owner,null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        send(get(endpoint+"/content"),owner,null).andExpect(status().isNotFound());
        worker.stop();
        try(var paths=Files.list(assets.resolve("video-attempts"))) { assertEquals(0,paths.count()); }
    }

    @Test void failedAttemptsReachTheCapAndOldUnreferencedFilesAreReconciled() throws Exception {
        String id=accepted(owner,invitation,"three-attempts",body(owner,invitation));
        String endpoint=invitation+"/cinematic/videos/"+id;
        for(int count=1;count<=3;count++) {
            jdbc.update("UPDATE cinematic_render_jobs SET next_attempt_at=UTC_TIMESTAMP(6) WHERE id=?",id);
            var claim=leases.claim(UUID.randomUUID().toString()).orElseThrow();
            assertEquals(count,claim.attempt());
            if(count==1) {
                Path abandoned=disk.createAttempt(claim.key());
                byte[] bytes=fixture();
                Files.write(abandoned.resolve(VideoDisk.OUTPUT),bytes);
                disk.publish(claim.key(),abandoned,metadata(bytes));
                Files.setLastModifiedTime(abandoned,java.nio.file.attribute.FileTime.from(java.time.Instant.now().minusSeconds(7300)));
                assertEquals(0,disk.reconcile(leases));
                assertTrue(leases.fail(claim,VideoFailure.retry(Failure.ENCODER_FAILED)));
                assertEquals(1,disk.reconcile(leases));
                assertFalse(Files.exists(abandoned));
                assertFalse(Files.exists(assets.resolve("videos").resolve(claim.key()+".mp4")));
            } else assertTrue(leases.fail(claim,VideoFailure.retry(Failure.ENCODER_FAILED)));
            send(get(endpoint),owner,null).andExpect(jsonPath("$.status").value(count==3?"FAILED":"QUEUED"))
                    .andExpect(jsonPath("$.retryable").value(count<3));
        }
        assertTrue(leases.claim(UUID.randomUUID().toString()).isEmpty());
    }

    private static byte[] fixture() {
        byte[] bytes=new byte[2048];
        for(int index=0;index<bytes.length;index++) bytes[index]=(byte)index;
        return bytes;
    }

    private static Metadata metadata(byte[] bytes) {
        return new Metadata(bytes.length,VideoSnapshotCodec.digest(bytes),1000,30,1080,1920,30,"h264",null);
    }

    private Actor actor() {
        String login=UUID.randomUUID()+"@example.test";
        String password=UUID.randomUUID()+"Aa9!";
        String phone=String.format(Locale.ROOT,"9%014d",new SecureRandom().nextLong(100000000000000L));
        long id=auth.register(new RegisterRequest(login,password,"Video test",phone)).id();
        return new Actor(users.findById(id).orElseThrow().getCustomer().getId(),auth.login(new LoginRequest(login,password)).accessToken());
    }

    private String invitation(Actor actor) throws Exception {
        var added=send(post("/api/v1/invitations").header("Idempotency-Key",UUID.randomUUID().toString()),actor,
                Map.of("brideName","अनाया","groomName","Kabir","weddingDate","2099-02-15","venue","Palace","templateCode","ROYAL_GOLD"));
        return "/api/v1/invitations/"+read(added.andExpect(status().isCreated())).path("invitationId").asLong();
    }

    private Submit body(Actor actor,String path) throws Exception {
        var options=new StoryboardDtos.Options("ROYAL_PALACE_01",1,"hi",null,false,null,null,null);
        var story=read(send(post(path+"/cinematic/storyboard"),actor,options).andExpect(status().isOk()));
        return new Submit(options,story.path("snapshotFingerprint").asText(),null);
    }

    private String accepted(Actor actor,String path,String key,Submit body) throws Exception {
        return read(submit(actor,path,key,body).andExpect(status().isAccepted())
                .andExpect(header().string("Location",containsString("/cinematic/videos/")))).path("id").asText();
    }

    private ResultActions submit(Actor actor,String path,String key,Submit body) throws Exception {
        return send(post(path+"/cinematic/videos").header("Idempotency-Key",key),actor,body);
    }

    private ResultActions send(MockHttpServletRequestBuilder request,Actor actor,Object body) throws Exception {
        request.header("Authorization","Bearer "+actor.token());
        if(body!=null) request.contentType("application/json").content(json.writeValueAsBytes(body));
        return mvc.perform(request);
    }

    private int statusOf(ResultActions response) { return response.andReturn().getResponse().getStatus(); }
    private JsonNode read(ResultActions response) { return json.readTree(response.andReturn().getResponse().getContentAsByteArray()); }
}
