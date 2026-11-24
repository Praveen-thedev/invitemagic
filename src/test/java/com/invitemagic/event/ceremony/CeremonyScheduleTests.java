package com.invitemagic.event.ceremony;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.auth.AuthService;
import com.invitemagic.auth.UserAccountRepository;
import com.invitemagic.auth.dto.LoginRequest;
import com.invitemagic.auth.dto.RegisterRequest;
import com.invitemagic.customer.Customer;
import com.invitemagic.event.WeddingEvent;
import com.invitemagic.invitation.Invitation;
import com.invitemagic.template.InvitationTemplate;
import jakarta.persistence.EntityManager;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ContextConfiguration(initializers = AuthTestInitializer.class)
class CeremonyScheduleTests {
    @TempDir static Path assets;
    @DynamicPropertySource static void storage(DynamicPropertyRegistry registry) {
        registry.add("app.storage.location", () -> assets.toString());
    }

    @Autowired WebApplicationContext context;
    @Autowired AuthService auth;
    @Autowired UserAccountRepository users;
    @Autowired PlatformTransactionManager transactions;
    @Autowired EntityManager entityManager;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    private MockMvc mvc;
    private Actor owner;
    private Actor other;
    private Wedding wedding;
    private record Actor(long user, long customer, String token) {}
    private record Wedding(long root, String first, String second) {}

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        owner = register();
        wedding = seed(owner);
    }

    @AfterEach void cleanup() {
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            for (Actor actor : new Actor[]{owner,other}) {
                if (actor == null) continue;
                for (String query : List.of(
                        "delete from WeddingCeremony c where c.wedding.id in (select w.id from WeddingEvent w where w.customer.id=:customer)",
                        "delete from AssetVersion a where a.customerId=:customer",
                        "delete from GenerationOperation g where g.customerId=:customer",
                        "delete from Invitation i where i.event.customer.id=:customer",
                        "delete from WeddingEvent w where w.customer.id=:customer",
                        "delete from UserAccount u where u.customer.id=:customer")) {
                    entityManager.createQuery(query).setParameter("customer", actor.customer()).executeUpdate();
                }
                entityManager.remove(entityManager.getReference(Customer.class, actor.customer()));
            }
        });
    }

    @Test void crudOnSharedWeddingPreservesVersionsAndContiguousOrder() throws Exception {
        var empty = send(get(wedding.first()),owner,null).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control",containsString("no-store")))
                .andExpect(jsonPath("$.primary.date").value("2099-02-15"))
                .andExpect(jsonPath("$.primary.venue").value("Primary venue"))
                .andExpect(jsonPath("$.ceremonies").isEmpty());
        assertEquals(0, token(tree(empty)));
        assertEquals(0, token(order(wedding.first(),0,List.of())));
        var a = add(wedding.first(),0,"हल्दी 💌");
        var b = add(wedding.second(),1,"Reception");
        long aId = row(a,0).get("id").asLong();
        long bId = row(b,1).get("id").asLong();
        assertEquals(b, read(wedding.first()));
        assertEquals(2, token(b));
        assertEquals("19:00",row(b,0).get("startTime").asText());
        assertEquals("2099-02-14",row(b,0).get("ceremonyDate").asText());
        assertTrue(row(b,0).hasNonNull("updatedAt"));

        var unchanged = tree(send(put(wedding.second()+"/"+aId),owner,body(2,0L,"  हल्दी 💌  "))
                .andExpect(status().isOk()));
        assertEquals(b,unchanged);
        assertEquals(b,order(wedding.first(),2,List.of(aId,bId)));
        var swapped = order(wedding.first(),2,List.of(bId,aId));
        assertEquals(3,token(swapped));
        assertEquals(bId,row(swapped,0).get("id").asLong());
        assertEquals(2,row(swapped,0).get("version").asLong());
        assertEquals(1,row(swapped,1).get("displayOrder").asInt());
        send(put(wedding.second()+"/"+aId),owner,body(3,0L,"Stale row"))
                .andExpect(status().isConflict());

        var edited = tree(send(put(wedding.second()+"/"+aId),owner,body(3,2L,"New title"))
                .andExpect(status().isOk()));
        assertEquals(4,token(edited));
        assertEquals("New title",row(edited,1).get("title").asText());
        var deleted = tree(send(deleteRow(wedding.first(),bId,4,2),owner,null).andExpect(status().isOk()));
        assertEquals(5,token(deleted));
        assertEquals(0,row(deleted,0).get("displayOrder").asInt());
        assertEquals(5,row(deleted,0).get("version").asLong());
        assertEquals(deleted,read(wedding.second()));
    }

    @Test void isolatesOwnersAndValidatesLocalizedProblemDetails() throws Exception {
        other = register();
        Wedding outside = seed(other);
        mvc.perform(get(wedding.first())).andExpect(status().isUnauthorized());
        send(get(wedding.first()),other,null).andExpect(status().isNotFound());
        send(post(outside.first()),owner,body(0,null,"Forbidden")).andExpect(status().isNotFound());
        long ownId = row(add(wedding.first(),0,"Owner"),0).get("id").asLong();
        var foreign = tree(send(post(outside.first()),other,body(0,null,"Private")).andExpect(status().isCreated()));
        long foreignId = row(foreign,0).get("id").asLong();
        send(put(wedding.first()+"/"+foreignId),owner,body(1,0L,"Forbidden")).andExpect(status().isNotFound());
        send(deleteRow(wedding.first(),foreignId,1,0),owner,null).andExpect(status().isNotFound());
        send(put(wedding.first()+"/order"),owner,reorder(1,List.of(foreignId))).andExpect(status().isBadRequest());
        send(put(wedding.first()+"/order"),owner,reorder(1,List.of())).andExpect(status().isBadRequest());
        send(put(wedding.first()+"/order"),owner,"{\"scheduleVersion\":1,\"ceremonyIds\":[null]}")
                .andExpect(status().isBadRequest());
        send(post(wedding.first()).header("Accept-Language","hi"),owner,body(1,null,"　"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("समारोह का शीर्षक ज़रूरी है"));
        send(post(wedding.first()),owner,body(1,null,"a".repeat(66_000)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("Ceremony request is too large"));
        send(put(wedding.first()+"/"+ownId).header("Accept-Language","hi"),owner,body(0,0L,"stale"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(containsString("दोबारा लोड करें")));
        assertEquals(1,token(read(wedding.first())));
    }

    @Test void rollsBackBothResequencingPhasesAndAggregateToken() throws Exception {
        var first = add(wedding.first(),0,"First");
        var second = add(wedding.first(),1,"Second");
        long a = row(first,0).get("id").asLong();
        long b = row(second,1).get("id").asLong();
        send(put(wedding.first()+"/order"),owner,reorder(2,List.of(a,a))).andExpect(status().isBadRequest());
        assertEquals(second,read(wedding.first()));

        var rollback = new TransactionTemplate(transactions);
        rollback.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        rollback.executeWithoutResult(tx -> {
            try {
                assertEquals(3,token(order(wedding.first(),2,List.of(b,a))));
                assertEquals(List.of(0,1),jdbc.queryForList(
                        "SELECT display_order FROM wedding_ceremonies WHERE wedding_event_id=? ORDER BY display_order",
                        Integer.class,wedding.root()));
                tx.setRollbackOnly();
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        assertEquals(second,read(wedding.first()));
    }

    @Test void concurrentWritersUseOneAggregateTokenAcrossInvitations() throws Exception {
        assertRace(() -> code(post(wedding.first()),body(0,null,"Alpha")),
                () -> code(post(wedding.second()),body(0,null,"Beta")),201);
        var two = add(wedding.first(),1,"Second");
        long a = row(two,0).get("id").asLong();
        long b = row(two,1).get("id").asLong();
        assertRace(() -> code(put(wedding.first()+"/"+a),body(2,0L,"Left")),
                () -> code(put(wedding.second()+"/"+a),body(2,0L,"Right")),200);
        var edited = read(wedding.first());
        assertEquals(3,token(edited));
        assertRace(() -> code(put(wedding.first()+"/"+a),body(3,1L,"Another edit")),
                () -> code(put(wedding.second()+"/order"),reorder(3,List.of(b,a))),200);
        var latest = read(wedding.second());
        assertEquals(4,token(latest));
        long rowVersion = latest.get("ceremonies").values().stream()
                .filter(c -> c.get("id").asLong()==b).findFirst().orElseThrow().get("version").asLong();
        assertRace(() -> code(deleteRow(wedding.first(),b,4,rowVersion),null),
                () -> code(put(wedding.second()+"/order"),reorder(4,List.of(
                        row(latest,1).get("id").asLong(),row(latest,0).get("id").asLong()))),200);
        assertEquals(5,token(read(wedding.first())));
    }

    @Test void concurrentAddsCannotExceedThirtyRows() throws Exception {
        for (int i=0; i<29; i++) add(wedding.first(),i,"Ceremony "+i);
        assertRace(() -> code(post(wedding.first()),body(29,null,"Last A")),
                () -> code(post(wedding.second()),body(29,null,"Last B")),201);
        var latest = read(wedding.first());
        assertEquals(30,token(latest));
        assertEquals(30,latest.get("ceremonies").size());
        send(post(wedding.second()),owner,body(30,null,"Beyond the limit")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Wedding ceremony limit reached"));
        assertEquals(latest,read(wedding.second()));
    }

    @Test void concurrentReadsSeeOnlyCommittedOrderAndMatchingToken() throws Exception {
        var first = add(wedding.first(),0,"A");
        var second = add(wedding.first(),1,"B");
        long a = row(first,0).get("id").asLong();
        long b = row(second,1).get("id").asLong();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var gate = new CountDownLatch(1);
            var writer = pool.submit(() -> {
                gate.await();
                for (long version=2; version<12; version++) {
                    order(wedding.first(),version,version%2==0 ? List.of(b,a) : List.of(a,b));
                }
                return true;
            });
            var reader = pool.submit(() -> {
                gate.countDown();
                for (int i=0; i<25; i++) {
                    var snapshot = read(wedding.second());
                    assertEquals(0,row(snapshot,0).get("displayOrder").asInt());
                    assertEquals(1,row(snapshot,1).get("displayOrder").asInt());
                    assertEquals(token(snapshot)%2==0 ? a : b,row(snapshot,0).get("id").asLong());
                }
                return true;
            });
            assertTrue(writer.get(25,TimeUnit.SECONDS));
            assertTrue(reader.get(25,TimeUnit.SECONDS));
        }
    }

    @Test void legacyEditCopiesScheduleAndSerializesWithSharedRootMutation() throws Exception {
        var before = add(wedding.first(),0,"Schedule survives");
        var gate = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var card = pool.submit(() -> {
                gate.await();
                String invitation = wedding.first().replace("/ceremonies","");
                return code(patch(invitation),"{\"venue\":\"Updated card venue\"}");
            });
            var update = pool.submit(() -> {
                gate.await();
                return code(post(wedding.second()),body(1,null,"Shared root addition"));
            });
            gate.countDown();
            assertEquals(200,card.get(25,TimeUnit.SECONDS));
            int mutation = update.get(25,TimeUnit.SECONDS);
            assertTrue(mutation == 201 || mutation == 409);
        }
        var source = read(wedding.second());
        var copied = read(wedding.first());
        assertEquals("Primary venue",source.get("primary").get("venue").asText());
        assertEquals("Updated card venue",copied.get("primary").get("venue").asText());
        assertEquals("Schedule survives",row(copied,0).get("title").asText());
        assertEquals(row(before,0).get("id").asLong(),row(source,0).get("id").asLong());
        assertNotEquals(row(source,0).get("id").asLong(),row(copied,0).get("id").asLong());
        assertTrue(token(copied)>=2);
        send(post(wedding.first()),owner,body(1,null,"Pre-edit token")).andExpect(status().isConflict());
    }

    private void assertRace(Callable<Integer> a, Callable<Integer> b, int success) throws Exception {
        var start = new CountDownLatch(1);
        var ready = new CountDownLatch(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> { ready.countDown();start.await();return a.call(); });
            var second = pool.submit(() -> { ready.countDown();start.await();return b.call(); });
            try {
                assertTrue(ready.await(10,TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            assertEquals(List.of(success,409),
                    List.of(first.get(20,TimeUnit.SECONDS),second.get(20,TimeUnit.SECONDS)).stream().sorted().toList());
        }
    }

    private Wedding seed(Actor actor) {
        return new TransactionTemplate(transactions).execute(tx -> {
            var template = entityManager.createQuery(
                    "select t from InvitationTemplate t where t.templateCode='ROYAL_GOLD'",InvitationTemplate.class)
                    .getSingleResult();
            var event = new WeddingEvent(entityManager.getReference(Customer.class,actor.customer()),"Mira","Dev",
                    LocalDate.of(2099,2,15),"Primary venue","Delhi");
            entityManager.persist(event);
            var first = new Invitation(event,template);
            var second = new Invitation(event,template);
            entityManager.persist(first);
            entityManager.persist(second);
            return new Wedding(event.getId(),endpoint(first),endpoint(second));
        });
    }

    private static String endpoint(Invitation invitation) {
        return "/api/v1/invitations/"+invitation.getId()+"/ceremonies";
    }

    private Actor register() {
        String login = UUID.randomUUID()+"@example.test";
        String password = UUID.randomUUID()+"Aa9!";
        String phone = String.format(Locale.ROOT,"9%014d",new SecureRandom().nextLong(100000000000000L));
        long user = auth.register(new RegisterRequest(login,password,"Ceremony fixture",phone)).id();
        return new Actor(user,users.findById(user).orElseThrow().getCustomer().getId(),
                auth.login(new LoginRequest(login,password)).accessToken());
    }

    private String body(long scheduleVersion,Long version,String title) {
        return json.writeValueAsString(new CeremonyDtos.Write(scheduleVersion,version,"HALDI",title,"2099-02-14",
                "19:00","21:00","Venue",null,null,"https://example.test/a",null,null,null));
    }

    private String reorder(long scheduleVersion,List<Long> ids) {
        return json.writeValueAsString(Map.of("scheduleVersion",scheduleVersion,"ceremonyIds",ids));
    }

    private static MockHttpServletRequestBuilder deleteRow(String path,long row,long token,long version) {
        return delete(path+"/"+row).param("scheduleVersion",Long.toString(token)).param("version",Long.toString(version));
    }

    private JsonNode add(String path,long token,String title) throws Exception {
        return tree(send(post(path),owner,body(token,null,title)).andExpect(status().isCreated()));
    }

    private JsonNode read(String path) throws Exception {
        return tree(send(get(path),owner,null).andExpect(status().isOk()));
    }

    private JsonNode order(String path,long token,List<Long> ids) throws Exception {
        return tree(send(put(path+"/order"),owner,reorder(token,ids)).andExpect(status().isOk()));
    }

    private ResultActions send(MockHttpServletRequestBuilder request,Actor actor,String body) throws Exception {
        request.header("Authorization","Bearer "+actor.token());
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(request);
    }

    private int code(MockHttpServletRequestBuilder request,String body) throws Exception {
        return send(request,owner,body).andReturn().getResponse().getStatus();
    }

    private JsonNode tree(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    private static long token(JsonNode snapshot) { return snapshot.get("scheduleVersion").asLong(); }
    private static JsonNode row(JsonNode snapshot,int index) { return snapshot.get("ceremonies").get(index); }
}
