package com.invitemagic.microsite;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.auth.AuthService;
import com.invitemagic.auth.dto.LoginRequest;
import com.invitemagic.auth.dto.RegisterRequest;
import com.invitemagic.storage.AssetKey;
import com.invitemagic.storage.AssetRetentionTransactions;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static com.invitemagic.microsite.MicrositeModels.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "app.microsite.public-origin=http://127.0.0.1:8190")
@ContextConfiguration(initializers = AuthTestInitializer.class)
class MicrositeIntegrationTests {
    private static final String INVITATIONS = "/api/v1/invitations";
    private static final String PUBLIC = "/api/v1/public/weddings/";
    @Autowired WebApplicationContext context;
    @Autowired AuthService auth;
    @Autowired JsonMapper json;
    @Autowired JdbcTemplate db;
    @Autowired AssetRetentionTransactions retention;
    MockMvc mvc;

    @BeforeEach void build() { mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test void publicationIsApprovedOnlyVersionedAndPinsMediaThroughCardEdits() throws Exception {
        String owner = actor(), stranger = actor();
        long id = invitation(owner);
        String ownerPath = path(id), slug = slug(), publicPath = PUBLIC + slug;
        mvc.perform(get(ownerPath)).andExpect(status().isUnauthorized());
        mvc.perform(post(ownerPath + "/preview").header("Authorization", stranger)).andExpect(status().isNotFound());
        mvc.perform(get(publicPath)).andExpect(status().isNotFound());
        mvc.perform(get("/w/" + slug)).andExpect(status().isNotFound())
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"));
        long event = ceremony(owner, id, "Approved Haldi", 0);
        ceremony(owner, id, "Private dinner", 1);
        Draft draft = draft(slug, "A celebration <script>as text</script>", List.of(event), true, false, null);
        send(put(ownerPath), owner, new Save(0L, draft), 200);
        JsonNode preview = preview(owner, ownerPath);
        assertTrue(preview.path("content").path("venue").isNull());
        assertEquals("Approved Haldi", preview.path("content").path("schedule").get(0).path("title").asString());
        mvc.perform(get(preview.path("privateImage").asString())).andExpect(status().isUnauthorized());
        mvc.perform(get(preview.path("privateImage").asString()).header("Authorization", stranger)).andExpect(status().isNotFound());

        Publish request = new Publish(1L, preview.path("fingerprint").asString());
        String key = UUID.randomUUID().toString();
        JsonNode first = publish(owner, ownerPath, key, request, 200);
        assertEquals(first, publish(owner, ownerPath, key, request, 200));
        publish(owner, ownerPath, key, new Publish(2L, request.fingerprint()), 409);
        assertEquals("http://127.0.0.1:8190/w/" + slug, first.path("publicUrl").asString());
        String revision = first.path("revision").asString();
        mvc.perform(get("/w/" + slug)).andExpect(status().isOk()).andExpect(header().exists("Content-Security-Policy"));
        String approved = mvc.perform(get(publicPath)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store")).andReturn().getResponse().getContentAsString();
        assertFalse(approved.contains("Private dinner"));
        assertFalse(approved.contains("Hidden venue"));
        assertFalse(approved.contains("invitationId"));
        assertFalse(approved.contains("assetKey"));
        assertFalse(approved.contains("privateVideo"));
        String png = publicPath + "/assets/png?revision=" + revision;
        byte[] card = mvc.perform(get(png)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertNotEquals(0, card.length);
        mvc.perform(head(png)).andExpect(status().isOk()).andExpect(header().string("Content-Length", Integer.toString(card.length)))
                .andExpect(content().bytes(new byte[0]));
        mvc.perform(get(publicPath + "/assets/png?revision=" + UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get(publicPath + "/assets/video?revision=" + revision)).andExpect(status().isNotFound());
        String oldKey = db.queryForObject("SELECT png_key FROM invitations WHERE id=?", String.class, id);
        send(put(ownerPath), owner, new Save(2L, draft(slug, "Changed story", List.of(event), true, false, null)), 200);
        JsonNode stale = preview(owner, ownerPath);
        send(patch(INVITATIONS + "/" + id), owner, Map.of("brideName", "Changed Bride"), 200);
        publish(owner, ownerPath, UUID.randomUUID().toString(), new Publish(3L, stale.path("fingerprint").asString()), 409);
        assertEquals("REFERENCED", retention.inspect(AssetKey.parse(oldKey).version()).reason());
        mvc.perform(get(png)).andExpect(status().isOk()).andExpect(content().bytes(card));
        assertEquals(approved, mvc.perform(get(publicPath)).andReturn().getResponse().getContentAsString());
        send(post(ownerPath + "/unpublish"), owner, new Revoke(3L), 200);
        mvc.perform(get(publicPath)).andExpect(status().isNotFound());
        mvc.perform(get(png)).andExpect(status().isNotFound());
        mvc.perform(get("/w/" + slug)).andExpect(status().isNotFound());
        assertEquals(first, publish(owner, ownerPath, key, request, 200));
        mvc.perform(get(publicPath)).andExpect(status().isNotFound());
        send(put(ownerPath), owner, new Save(4L, draft(slug(), null, List.of(), false, false, null)), 409);
    }

    @Test void collisionsMalformedRequestsScheduleConflictsAndConcurrentPublicationFailClosed() throws Exception {
        String owner = actor(), second = actor();
        long id = invitation(owner), other = invitation(second);
        String slug = slug(), path = path(id);
        send(put(path), owner, new Save(0L, draft("admin", null, List.of(), false, false, null)), 400);
        send(put(path), owner, new Save(0L, draft(slug, null, List.of(), false, false, "https://host.test/%0d")), 400);
        mvc.perform(put(path).header("Authorization", owner).contentType("application/json").content(" ".repeat(65 * 1024)))
                .andExpect(status().isBadRequest());
        mvc.perform(put(path).header("Authorization", owner).contentType("application/json")
                .content("{\"version\":0,\"version\":1,\"draft\":{}}")) .andExpect(status().isBadRequest());
        long ceremony = ceremony(owner, id, "Haldi", 0);
        send(put(path), owner, new Save(0L, draft(slug, null, List.of(ceremony), false, false, null)), 200);
        send(put(path(other)), second, new Save(0L, draft(slug, null, List.of(), false, false, null)), 409);
        JsonNode old = preview(owner, path);
        ceremony(owner, id, "Wedding", 1);
        publish(owner, path, UUID.randomUUID().toString(), new Publish(1L, old.path("fingerprint").asString()), 409);
        Publish proposed = new Publish(1L, preview(owner, path).path("fingerprint").asString());
        try(var pool = Executors.newFixedThreadPool(2)) {
            var barrier = new CyclicBarrier(2);
            Callable<Integer> contender = () -> {
                barrier.await(5, TimeUnit.SECONDS);
                return mvc.perform(post(path + "/publish").header("Authorization", owner)
                        .header("Idempotency-Key", UUID.randomUUID()).contentType("application/json")
                        .content(json.writeValueAsString(proposed))).andReturn().getResponse().getStatus();
            };
            var left = pool.submit(contender); var right = pool.submit(contender);
            assertEquals(Set.of(200, 409), Set.of(left.get(20, TimeUnit.SECONDS), right.get(20, TimeUnit.SECONDS)));
        }
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM wedding_microsite_publications WHERE invitation_id=?", Integer.class, id));
    }

    @Test void countdownUsesExplicitLocalTimeAndRejectsAmbiguousOffsets() {
        Draft base = draft("sample", null, List.of(), false, false, null);
        assertNull(MicrositeService.countdown(LocalDate.of(2099, 2, 15), base));
        assertEquals(Instant.parse("2099-02-15T12:00:00Z"), MicrositeService.countdown(LocalDate.of(2099, 2, 15),
                timed(base, "17:30", "Asia/Kolkata")));
        assertThrows(ResponseStatusException.class, () -> MicrositeService.countdown(LocalDate.of(2030, 11, 3), timed(base, "01:30", "America/New_York")));
        assertThrows(ResponseStatusException.class, () -> MicrositeService.countdown(LocalDate.of(2030, 3, 10), timed(base, "02:30", "America/New_York")));
    }

    @Test void guestCredentialsStayScopedAndRsvpUsesExistingSeatAndRevocationRules() throws Exception {
        String owner = actor();
        long id = invitation(owner), wrong = invitation(owner);
        String slug = slug(), path = path(id), target = PUBLIC + slug + "/guest";
        send(patch(INVITATIONS + "/" + id + "/rsvp-settings"), owner, Map.of("enabled", true, "maxPartySize", 2), 200);
        JsonNode guest = send(post(INVITATIONS + "/" + id + "/guests"), owner,
                Map.of("guestName", "Private guest", "email", "fixture@example.test", "invitedSeats", 2), 201);
        String guestPath = INVITATIONS + "/" + id + "/guests/" + guest.path("id").asLong() + "/share-links";
        JsonNode personal = send(post(guestPath), owner, Map.of(), 201);
        JsonNode expired = send(post(guestPath), owner, Map.of(), 201);
        db.update("UPDATE invitation_share_links SET expires_at=UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE WHERE id=?", expired.path("id").asLong());
        JsonNode otherGuest = send(post(INVITATIONS + "/" + wrong + "/guests"), owner,
                Map.of("guestName", "Other guest", "invitedSeats", 1), 201);
        var wrongToken = send(post(INVITATIONS + "/" + wrong + "/guests/" + otherGuest.path("id").asLong() + "/share-links"),
                owner, Map.of(), 201).path("token").asString();
        send(put(path), owner, new Save(0L, draft(slug, null, List.of(), false, true, null)), 200);
        publish(owner, path, UUID.randomUUID().toString(), new Publish(1L, preview(owner, path).path("fingerprint").asString()), 200);
        String token = personal.path("token").asString();
        mvc.perform(get(target)).andExpect(status().isNotFound());
        for(String invalidToken : List.of(wrongToken, expired.path("token").asString(), "A".repeat(43))) {
            mvc.perform(get(target).header("X-Wedding-Guest", invalidToken)).andExpect(status().isNotFound());
        }
        mvc.perform(get(target).header("X-Wedding-Guest", token)).andExpect(status().isOk())
                .andExpect(content().json("{\"seats\":2}", org.springframework.test.json.JsonCompareMode.STRICT));
        String reply = "/api/v1/public/guests/" + token + "/rsvp";
        mvc.perform(post(reply).contentType("application/json").content("{\"response\":\"ATTENDING\",\"attendeeCount\":3}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(reply).contentType("application/json").content("{\"response\":\"ATTENDING\",\"attendeeCount\":2}"))
                .andExpect(status().isOk());
        mvc.perform(post(guestPath+"/"+personal.path("id").asLong()+"/revoke").header("Authorization",owner))
                .andExpect(status().isNoContent());
        mvc.perform(get(target).header("X-Wedding-Guest", token)).andExpect(status().isNotFound());
        assertEquals(2, db.queryForObject("SELECT attendee_count FROM invitation_rsvps WHERE invitation_id=?", Integer.class, id));
    }

    @Test void publicReadLimiterIsBoundedAndDoesNotConfuseMissingWithRevoked() throws Exception {
        String first = PUBLIC + slug(), second = PUBLIC + slug();
        for (int i=0;i<60;i++) mvc.perform(get(i%2==0?first:second).with(req->{req.setRemoteAddr("192.0.2.23");return req;}))
                .andExpect(status().isNotFound());
        mvc.perform(get(first).with(req->{req.setRemoteAddr("192.0.2.23");return req;}))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After","60"));
        mvc.perform(get(first).with(req->{req.setRemoteAddr("192.0.2.24");return req;})).andExpect(status().isNotFound());
    }

    private long ceremony(String owner, long id, String title, long version) throws Exception {
        JsonNode schedule = send(post(INVITATIONS + "/" + id + "/ceremonies"), owner, Map.of("scheduleVersion", version,
                "title", title, "ceremonyType", "HALDI", "ceremonyDate", "2099-02-14", "venueName", "Secret address",
                "description", "Private ceremony notes", "dressCode", "Private dress code"), 201);
        return schedule.path("ceremonies").get((int)version).path("id").asLong();
    }

    private Draft draft(String slug, String story, List<Long> events, boolean card, boolean rsvp, String map) {
        return new Draft(slug, Theme.FLORAL_ROMANCE, "hi", true, true, map!=null, map, events, false, false,
                story, null, "#विवाह", null, null, card, null, rsvp);
    }

    private Draft timed(Draft base, String time, String zone) {
        return new Draft(base.slug(), base.theme(), base.locale(), true, true, false, null, List.of(),
                false, false, null, null, null, time, zone, false, null, false).normalized();
    }

    private String actor() {
        String login = UUID.randomUUID() + "@website.test", password = UUID.randomUUID() + "Aa9!";
        String phone = "7" + String.format("%014d", new SecureRandom().nextLong(100000000000000L));
        auth.register(new RegisterRequest(login, password, "Website fixture", phone));
        return "Bearer " + auth.login(new LoginRequest(login, password)).accessToken();
    }

    private long invitation(String owner) throws Exception {
        return send(post(INVITATIONS).header("Idempotency-Key", UUID.randomUUID()), owner, Map.of("brideName", "Anaya Sharma",
                "groomName", "Kabir Dev", "weddingDate", "2099-02-15", "venue", "Hidden venue", "city", "Jaipur", "templateCode", "ROYAL_GOLD"), 201)
                .path("invitationId").asLong();
    }

    private JsonNode preview(String owner, String path) throws Exception { return send(post(path + "/preview"), owner, null, 200); }
    private JsonNode publish(String owner, String path, String key, Publish body, int status) throws Exception {
        return send(post(path + "/publish").header("Idempotency-Key", key).header("Host", "fake.example.test"), owner, body, status);
    }

    private JsonNode send(MockHttpServletRequestBuilder request, String owner, Object body, int status) throws Exception {
        request.header("Authorization", owner);
        if(body != null) request.contentType("application/json").content(json.writeValueAsString(body));
        byte[] bytes=mvc.perform(request).andExpect(status().is(status)).andReturn().getResponse().getContentAsByteArray();
        return json.readTree(new String(bytes, StandardCharsets.UTF_8));
    }

    private static String slug() { return "sample-" + UUID.randomUUID().toString().substring(0, 8); }
    private static String path(long id) { return INVITATIONS + "/" + id + "/microsite"; }
}
