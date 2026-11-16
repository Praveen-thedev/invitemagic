package com.invitemagic.auth;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.auth.dto.*;
import com.invitemagic.customer.Customer;
import com.invitemagic.event.WeddingEvent;
import com.invitemagic.invitation.Invitation;
import com.invitemagic.template.InvitationTemplate;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.*;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ContextConfiguration(initializers = AuthTestInitializer.class)
class AuthenticationAuthorizationTests {
    @TempDir static Path storage;
    @DynamicPropertySource static void storage(DynamicPropertyRegistry properties) {
        properties.add("app.storage.location", () -> storage.toString());
    }
    @Autowired WebApplicationContext context;
    @Autowired AuthService auth;
    @Autowired UserAccountRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired JwtEncoder encoder;
    @Autowired JwtDecoder decoder;
    @Autowired JwtProperties jwt;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    @Autowired JsonMapper json;
    private MockMvc mvc;
    private TransactionTemplate tx;
    private String password;
    private String loginA;
    private String loginB;
    private String phoneA;
    private String phoneB;
    private String tokenA;
    private String tokenB;
    private Long userA;
    private Long userB;
    private Long customerA;
    private Long customerB;
    private Long invitationA;
    private Long invitationB;
    private Long legacyCustomer;
    private String legacyPhone;
    private final List<Long> customerFixtures = new ArrayList<>();

    @BeforeEach void setUp() throws Exception {
        tx = new TransactionTemplate(manager);
        String testClientAddress=UUID.randomUUID().toString();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").with(request->{request.setRemoteAddr(testClientAddress); return request;})).build();
        password = UUID.randomUUID() + "X9!";
        loginA = UUID.randomUUID() + "@example.test";
        loginB = UUID.randomUUID() + "@example.test";
        phoneA = phone(); phoneB = phone();
        userA = auth.register(new RegisterRequest(loginA, password, "Customer A", phoneA)).id();
        userB = auth.register(new RegisterRequest(loginB, password, "Customer B", phoneB)).id();
        customerA = users.findById(userA).orElseThrow().getCustomer().getId();
        customerB = users.findById(userB).orElseThrow().getCustomer().getId();
        customerFixtures.addAll(List.of(customerA, customerB));
        tokenA = auth.login(new LoginRequest(loginA, password)).accessToken();
        tokenB = auth.login(new LoginRequest(loginB, password)).accessToken();
        legacyPhone = phone();
        tx.executeWithoutResult(status -> {
            Customer legacy = new Customer(legacyPhone); em.persist(legacy);
            legacyCustomer = legacy.getId(); customerFixtures.add(legacyCustomer);
            invitationA = fixtureInvitation(customerA);
            invitationB = fixtureInvitation(customerB);
            fixtureInvitation(legacyCustomer);
        });
    }

    private String phone() { return "9" + String.format("%014d", new java.security.SecureRandom().nextLong(100_000_000_000_000L)); }

    private Long fixtureInvitation(Long customer) {
        InvitationTemplate template = em.createQuery("select t from InvitationTemplate t where t.templateCode = 'ROYAL_GOLD'", InvitationTemplate.class)
                .getSingleResult();
        WeddingEvent event = new WeddingEvent(em.getReference(Customer.class, customer), "Ananya", "Arjun",
                LocalDate.of(2099, 2, 15), "Palace", "Delhi");
        em.persist(event);
        Invitation invitation = new Invitation(event, template); em.persist(invitation);
        try {
            Path png = Files.write(storage.resolve("fixture-" + invitation.getId() + ".png"), com.invitemagic.TestAssets.oldPng());
            Path pdf = Files.write(storage.resolve("fixture-" + invitation.getId() + ".pdf"), com.invitemagic.TestAssets.oldPdf());
            invitation.setFiles(png.toString(), pdf.toString());
        } catch (java.io.IOException exception) { throw new RuntimeException(exception); }
        return invitation.getId();
    }

    @AfterEach void cleanup() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        tx.executeWithoutResult(status -> {
            for (Long customer : customerFixtures) {
                em.createQuery("delete from AssetVersion v where v.customerId=:id").setParameter("id",customer).executeUpdate();
                em.createQuery("delete from GenerationOperation g where g.customerId=:id").setParameter("id",customer).executeUpdate();
                em.createQuery("delete from InvitationRsvp r where r.invitation.event.customer.id = :id").setParameter("id",customer).executeUpdate();
                em.createNativeQuery("delete s from invitation_rsvp_settings s join invitations i on i.id=s.invitation_id join wedding_events e on e.id=i.event_id where e.customer_id=:id")
                        .setParameter("id",customer).executeUpdate();
                em.createQuery("delete from InvitationShareLink s where s.invitation.event.customer.id = :id")
                        .setParameter("id", customer).executeUpdate();
                em.createQuery("delete from InvitationGuest g where g.invitation.event.customer.id=:id").setParameter("id",customer).executeUpdate();
                em.createQuery("select u from UserAccount u where u.customer.id = :id", UserAccount.class)
                        .setParameter("id", customer).getResultList().forEach(em::remove);
                em.createQuery("select i from Invitation i where i.event.customer.id = :id", Invitation.class)
                        .setParameter("id", customer).getResultList().forEach(em::remove);
                em.flush();
                em.createQuery("select e from WeddingEvent e where e.customer.id = :id", WeddingEvent.class)
                        .setParameter("id", customer).getResultList().forEach(em::remove);
                em.flush();
                em.remove(em.getReference(Customer.class, customer));
            }
        });
    }

    private MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }
    private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder bearer(
            org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder request,String token) {
        request.header("Authorization","Bearer "+token); return request;
    }

    private String guestBase() { return "/api/v1/invitations/"+invitationA+"/guests"; }
    private long addGuest(String name,int seats) throws Exception {
        String body=json.writeValueAsString(Map.of("guestName",name,"invitedSeats",seats,"email","private@example.test"));
        String result=mvc.perform(bearer(post(guestBase()),tokenA).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(result).get("id").asLong();
    }
    private tools.jackson.databind.JsonNode guestLink(long guest) throws Exception {
        String result=mvc.perform(bearer(post(guestBase()+"/"+guest+"/share-links"),tokenA))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(result);
    }
    @Test void guestCrudScopesVersionsAndExport() throws Exception {
        long guest=addGuest("=SUM(1,2)",2);
        mvc.perform(bearer(get(guestBase()+"?status=PENDING&search=SUM&size=1"),tokenA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].status").value("PENDING"));
        mvc.perform(bearer(get(guestBase()+"/export"),tokenA)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","private, no-store"))
                .andExpect(result->assertTrue(result.getResponse().getContentAsString().contains("'=SUM")));
        String patch="{\"guestName\":\"Renamed\",\"version\":0}";
        mvc.perform(bearer(patch(guestBase()+"/"+guest),tokenA).contentType("application/json").content(patch)).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));
        mvc.perform(bearer(patch(guestBase()+"/"+guest),tokenA).contentType("application/json").content(patch)).andExpect(status().isConflict());
        mvc.perform(get(guestBase())).andExpect(status().isUnauthorized());
        for(String suffix:List.of("","/"+guest,"/export","/summary")) mvc.perform(bearer(get(guestBase()+suffix),tokenB)).andExpect(status().isNotFound());
        mvc.perform(bearer(post(guestBase()+"/"+guest+"/share-links"),tokenB)).andExpect(status().isNotFound());
        mvc.perform(bearer(delete(guestBase()+"/"+guest),tokenB)).andExpect(status().isNotFound());
        mvc.perform(bearer(patch(guestBase()+"/"+guest),tokenB).contentType("application/json").content(patch)).andExpect(status().isNotFound());
        mvc.perform(bearer(get("/api/v1/invitations/"+invitationB+"/guests/"+guest),tokenB)).andExpect(status().isNotFound());
        mvc.perform(bearer(delete(guestBase()+"/"+guest),tokenA)).andExpect(status().isNoContent());
        mvc.perform(bearer(get(guestBase()+"/summary"),tokenA)).andExpect(jsonPath("$.totalGuests").value(0));
    }

    @Test void csvImportIsAtomicDuplicateAwareAndFormulaSafe() throws Exception {
        String csv="\uFEFFguestName,email,phoneNumber,householdName,invitedSeats\r\n\"Riya, Sharma\",riya@example.test,+919876543210,Family,2\r\n=SUM(1),,,Other,1\r\n";
        var file=new org.springframework.mock.web.MockMultipartFile("file","guests.csv","text/csv",csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(bearer(multipart(guestBase()+"/import").file(file),tokenA)).andExpect(status().isOk()).andExpect(jsonPath("$.imported").value(2));
        mvc.perform(bearer(multipart(guestBase()+"/import").file(file),tokenA)).andExpect(status().isConflict());
        mvc.perform(bearer(multipart(guestBase()+"/import").file(file),tokenB)).andExpect(status().isNotFound());
        String invalid="guestName,email,phoneNumber,householdName,invitedSeats\nNew,,,,1\nBad,,,,99\n";
        mvc.perform(bearer(multipart(guestBase()+"/import").file(new org.springframework.mock.web.MockMultipartFile("file","bad.csv","text/csv",invalid.getBytes())),tokenA))
                .andExpect(status().isBadRequest());
        mvc.perform(bearer(multipart(guestBase()+"/import").file(new org.springframework.mock.web.MockMultipartFile("file","large.csv","text/csv",new byte[2*1024*1024+1])),tokenA))
                .andExpect(status().isPayloadTooLarge());
        mvc.perform(bearer(get(guestBase()+"/summary"),tokenA)).andExpect(jsonPath("$.totalGuests").value(2)).andExpect(jsonPath("$.invitedSeats").value(3));
        mvc.perform(bearer(get(guestBase()+"/export"),tokenA)).andExpect(result->assertTrue(result.getResponse().getContentAsString().contains("'=SUM")));
        for(String bad:List.of("guestName,email,phoneNumber,householdName,invitedSeats\n\"unterminated", "wrong,header\nRiya,1\n",
                "guestName,email,phoneNumber,householdName,invitedSeats\n"+"Guest,,,,1\n".repeat(1001))) {
            mvc.perform(bearer(multipart(guestBase()+"/import").file(new org.springframework.mock.web.MockMultipartFile("file","bad.csv","text/csv",bad.getBytes())),tokenA))
                    .andExpect(result->assertTrue(List.of(400,409).contains(result.getResponse().getStatus())));
        }
    }

    @Test void personalizedLinkUpdatesOneCanonicalRsvpAndCannotCrossScopes() throws Exception {
        long guest=addGuest("Rahul",2); enableRsvp(); var link=guestLink(guest); String token=link.get("token").asString();
        String route="/api/v1/public/guests/"+token;
        mvc.perform(get(route+"/invitation")).andExpect(status().isOk()).andExpect(jsonPath("$.salutation").value("Rahul"))
                .andExpect(jsonPath("$.email").doesNotExist()).andExpect(jsonPath("$.invitation.imageUrl").value(route+"/image"))
                .andExpect(header().string("Referrer-Policy","no-referrer"));
        mvc.perform(get(route+"/image")).andExpect(status().isOk());
        mvc.perform(get(route+"/pdf")).andExpect(status().isOk());
        String accepted="{\"response\":\"ATTENDING\",\"attendeeCount\":2}";
        for(int repeat=0;repeat<2;repeat++) mvc.perform(post(route+"/rsvp").contentType("application/json").content(accepted)).andExpect(status().isOk());
        mvc.perform(bearer(get(guestBase()+"/summary"),tokenA)).andExpect(jsonPath("$.acceptedGuests").value(1))
                .andExpect(jsonPath("$.confirmedAttendees").value(2));
        mvc.perform(bearer(patch(guestBase()+"/"+guest),tokenA).contentType("application/json").content("{\"invitedSeats\":1,\"version\":0}"))
                .andExpect(status().isConflict());
        mvc.perform(bearer(get(guestBase()+"?status=ACCEPTED"),tokenA)).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(post(route+"/rsvp").contentType("application/json").content("{\"response\":\"ATTENDING\",\"attendeeCount\":3}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(route+"/rsvp").contentType("application/json").content("{\"response\":\"ATTENDING\",\"attendeeCount\":1,\"guestId\":999}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/public/invitations/"+token)).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/public/shares/"+token+"/rsvps").header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
                .content("{\"guestName\":\"Spoof\",\"response\":\"ATTENDING\",\"attendeeCount\":1}")).andExpect(status().isNotFound());
        String generic=rsvpShare();
        mvc.perform(get("/api/v1/public/guests/"+generic+"/invitation")).andExpect(status().isNotFound());
        mvc.perform(bearer(get(guestBase()),token)).andExpect(status().isUnauthorized());
        mvc.perform(post(route+"/rsvp").contentType("application/json").content("{\"response\":\"DECLINED\",\"attendeeCount\":0}"))
                .andExpect(status().isOk());
        mvc.perform(bearer(get(guestBase()+"/summary"),tokenA)).andExpect(jsonPath("$.declinedGuests").value(1)).andExpect(jsonPath("$.confirmedAttendees").value(0));
        mvc.perform(bearer(post(guestBase()+"/"+guest+"/share-links/"+link.get("id").asLong()+"/revoke"),tokenB)).andExpect(status().isNotFound());
        long secondGuest=addGuest("Other",1);
        mvc.perform(bearer(post(guestBase()+"/"+secondGuest+"/share-links/"+link.get("id").asLong()+"/revoke"),tokenA)).andExpect(status().isNotFound());
        mvc.perform(bearer(post(guestBase()+"/"+guest+"/share-links/"+link.get("id").asLong()+"/revoke"),tokenA)).andExpect(status().isNoContent());
        mvc.perform(get(route+"/invitation")).andExpect(status().isNotFound());
        mvc.perform(post(route+"/rsvp").contentType("application/json").content(accepted)).andExpect(status().isNotFound());
    }

    @Test void deletedAndExpiredGuestsCannotUsePersonalizedLinks() throws Exception {
        long guest=addGuest("Guest",1); enableRsvp(); var link=guestLink(guest); String token=link.get("token").asString();
        tx.executeWithoutResult(status->em.createQuery("update InvitationShareLink s set s.expiresAt=:expiry where s.id=:id")
                .setParameter("expiry",Instant.now().minusSeconds(1)).setParameter("id",link.get("id").asLong()).executeUpdate());
        mvc.perform(get("/api/v1/public/guests/"+token+"/invitation")).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/public/guests/"+token+"/rsvp").contentType("application/json").content("{\"response\":\"DECLINED\",\"attendeeCount\":0}"))
                .andExpect(status().isNotFound());
        var other=guestLink(guest); String otherToken=other.get("token").asString();
        mvc.perform(bearer(delete(guestBase()+"/"+guest),tokenA)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/public/guests/"+otherToken+"/invitation")).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/public/guests/"+otherToken+"/rsvp").contentType("application/json").content("{\"response\":\"DECLINED\",\"attendeeCount\":0}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/public/guests/malformed/invitation")).andExpect(status().isNotFound());
    }

    @Test void concurrentPersonalizedRsvpsHaveOneCanonicalRow() throws Exception {
        long guest=addGuest("Concurrent",2); enableRsvp(); String token=guestLink(guest).get("token").asString();
        String route="/api/v1/public/guests/"+token+"/rsvp";
        var barrier=new java.util.concurrent.CyclicBarrier(2);
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var results=new ArrayList<java.util.concurrent.Future<Integer>>();
            for(int count:List.of(1,2)) results.add(executor.submit(()->{
                barrier.await(10,java.util.concurrent.TimeUnit.SECONDS);
                return mvc.perform(post(route).contentType("application/json").content("{\"response\":\"ATTENDING\",\"attendeeCount\":"+count+"}"))
                        .andReturn().getResponse().getStatus();
            }));
            int successes=0;
            for(var result:results) { int status=result.get(20,java.util.concurrent.TimeUnit.SECONDS); assertTrue(List.of(200,409).contains(status)); if(status==200)successes++; }
            assertTrue(successes>=1);
        }
        mvc.perform(post(route).contentType("application/json").content("{\"response\":\"ATTENDING\",\"attendeeCount\":2}"))
                .andExpect(status().isOk());
        mvc.perform(bearer(get(guestBase()+"/summary"),tokenA)).andExpect(jsonPath("$.totalGuests").value(1))
                .andExpect(jsonPath("$.acceptedGuests").value(1)).andExpect(jsonPath("$.confirmedAttendees").value(2));
        mvc.perform(bearer(get(rsvpListRoute()+"/summary"),tokenA)).andExpect(jsonPath("$.totalResponses").value(1));
        mvc.perform(bearer(delete(guestBase()+"/"+guest),tokenA)).andExpect(status().isNoContent());
        mvc.perform(bearer(get(guestBase()+"/summary"),tokenA)).andExpect(jsonPath("$.totalGuests").value(0));
        mvc.perform(bearer(get(rsvpListRoute()+"/summary"),tokenA)).andExpect(jsonPath("$.totalResponses").value(0));
    }

    private String rsvpShare() throws Exception {
        String response=mvc.perform(bearer(post("/api/v1/invitations/"+invitationA+"/share-links"),tokenA))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("token").asString();
    }
    private String rsvpSettingsRoute() { return "/api/v1/invitations/"+invitationA+"/rsvp-settings"; }
    private MockHttpServletRequestBuilder rsvpPost(String route) { return post(route).header("Idempotency-Key",UUID.randomUUID().toString()); }
    private String rsvpListRoute() { return "/api/v1/invitations/"+invitationA+"/rsvps"; }
    private void enableRsvp() throws Exception {
        mvc.perform(bearer(patch(rsvpSettingsRoute()),tokenA).contentType("application/json")
                .content("{\"enabled\":true,\"maxPartySize\":5}" )).andExpect(status().isOk());
    }
    @Test void rsvpLifecycleOwnershipSummaryAndRegeneration() throws Exception {
        String token=rsvpShare(), route="/api/v1/public/shares/"+token+"/rsvps";
        String attending="{\"guestName\":\"  Riya  \",\"response\":\"ATTENDING\",\"attendeeCount\":2,\"message\":\"<script>alert(1)</script>\"}";
        mvc.perform(rsvpPost(route).contentType("application/json").content(attending)).andExpect(status().isConflict());
        enableRsvp();
        mvc.perform(rsvpPost(route).contentType("application/json").content(attending)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.guestName").doesNotExist()).andExpect(jsonPath("$.token").doesNotExist());
        for(String response:List.of("DECLINED","MAYBE")) mvc.perform(rsvpPost(route).contentType("application/json")
                .content("{\"guestName\":\"Riya\",\"response\":\""+response+"\",\"attendeeCount\":0}" )).andExpect(status().isCreated());
        mvc.perform(get(rsvpListRoute())).andExpect(status().isUnauthorized());
        for(String suffix:List.of("","/summary")) mvc.perform(bearer(get(rsvpListRoute()+suffix),tokenB)).andExpect(status().isNotFound());
        mvc.perform(bearer(patch(rsvpSettingsRoute()),tokenB).contentType("application/json").content("{\"enabled\":true,\"maxPartySize\":5}"))
                .andExpect(status().isNotFound());
        mvc.perform(bearer(get(rsvpListRoute()+"?size=1&sort=createdAt,desc"),tokenA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.size").value(1));
        mvc.perform(bearer(get(rsvpListRoute()+"/summary"),tokenA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalResponses").value(3)).andExpect(jsonPath("$.confirmedAttendees").value(2))
                .andExpect(jsonPath("$.attendingResponses").value(1)).andExpect(jsonPath("$.declinedResponses").value(1))
                .andExpect(jsonPath("$.maybeResponses").value(1));
        mvc.perform(bearer(patch("/api/v1/invitations/"+invitationA),tokenA).contentType("application/json").content("{\"venue\":\"Updated\"}"))
                .andExpect(status().isOk());
        mvc.perform(bearer(get(rsvpListRoute()+"/summary"),tokenA)).andExpect(jsonPath("$.totalResponses").value(3));
        tx.executeWithoutResult(status->em.createQuery("update InvitationShareLink s set s.revokedAt=:now where s.invitation.id=:id")
                .setParameter("now",Instant.now()).setParameter("id",invitationA).executeUpdate());
        mvc.perform(rsvpPost(route).contentType("application/json").content(attending)).andExpect(status().isNotFound());
        mvc.perform(bearer(get(rsvpListRoute()),tokenA)).andExpect(status().isOk());
    }
    @Test void rsvpValidationExpiryAndDeadline() throws Exception {
        String token=rsvpShare(), route="/api/v1/public/shares/"+token+"/rsvps"; enableRsvp();
        for(String data:List.of("{\"guestName\":\" \"}","{\"guestName\":\"R\",\"response\":\"UNKNOWN\",\"attendeeCount\":0}",
                "{\"guestName\":\"R\",\"response\":\"DECLINED\",\"attendeeCount\":1}",
                "{\"guestName\":\"R\",\"response\":\"ATTENDING\",\"attendeeCount\":0}",
                "{\"guestName\":\"R\",\"response\":\"ATTENDING\",\"attendeeCount\":6}",
                "{\"guestName\":\"R\",\"response\":\"MAYBE\",\"attendeeCount\":1}",
                "{\"guestName\":\"R\",\"response\":\"ATTENDING\",\"attendeeCount\":1,\"message\":\""+"x".repeat(1001)+"\"}"))
            mvc.perform(rsvpPost(route).contentType("application/json").content(data)).andExpect(status().isBadRequest());
        String valid="{\"guestName\":\"R\",\"response\":\"ATTENDING\",\"attendeeCount\":1}";
        mvc.perform(rsvpPost("/api/v1/public/shares/malformed/rsvps").contentType("application/json").content(valid)).andExpect(status().isNotFound());
        mvc.perform(bearer(patch(rsvpSettingsRoute()),tokenA).contentType("application/json")
                .content("{\"enabled\":true,\"deadline\":\"2000-01-01T00:00:00Z\",\"maxPartySize\":5}" )).andExpect(status().isOk());
        mvc.perform(rsvpPost(route).contentType("application/json").content(valid)).andExpect(status().isConflict());
        mvc.perform(get("/api/v1/public/invitations/"+token)).andExpect(status().isOk());
        enableRsvp();
        tx.executeWithoutResult(status->em.createQuery("update InvitationShareLink s set s.expiresAt=:now where s.invitation.id=:id")
                .setParameter("now",Instant.now().minusSeconds(10)).setParameter("id",invitationA).executeUpdate());
        mvc.perform(rsvpPost(route).contentType("application/json").content(valid)).andExpect(status().isNotFound());
    }

    @Test void secureSharingLifecycle() throws Exception {
        String route="/api/v1/invitations/"+invitationA+"/share-links";
        mvc.perform(post(route)).andExpect(status().isUnauthorized());
        mvc.perform(bearer(post(route),tokenB)).andExpect(status().isNotFound());
        mvc.perform(bearer(get(route),tokenB)).andExpect(status().isNotFound());
        String response=mvc.perform(bearer(post(route),tokenA).contentType("application/json").content("{}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var created=json.readTree(response); String token=created.get("token").asString(); long link=created.get("id").asLong();
        assertEquals(43,token.length());
        String hash=tx.execute(status->em.createQuery("select s.tokenHash from InvitationShareLink s where s.id=:id",String.class).setParameter("id",link).getSingleResult());
        assertNotEquals(token,hash); assertEquals(64,hash.length());
        mvc.perform(bearer(get(route),tokenA)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].token").doesNotExist()).andExpect(jsonPath("$[0].tokenHash").doesNotExist());
        String guest="/api/v1/public/invitations/"+token;
        mvc.perform(get(guest)).andExpect(status().isOk()).andExpect(jsonPath("$.brideName").value("Ananya"))
                .andExpect(jsonPath("$.customerId").doesNotExist()).andExpect(jsonPath("$.id").doesNotExist())
                .andExpect(header().string("Referrer-Policy","no-referrer"))
                .andExpect(header().string("Cache-Control","private, no-store"));
        for(String suffix:List.of("/image","/pdf")) mvc.perform(get(guest+suffix)).andExpect(status().isOk());
        mvc.perform(bearer(get("/api/v1/invitations/"+invitationA),token)).andExpect(status().isUnauthorized());
        mvc.perform(bearer(delete(route+"/"+link),tokenB)).andExpect(status().isNotFound());
        tx.executeWithoutResult(status->em.find(Invitation.class,invitationA).setPngPath(null));
        mvc.perform(get(guest+"/image")).andExpect(status().isNotFound());
        mvc.perform(bearer(delete(route+"/"+link),tokenA)).andExpect(status().isNoContent());
        mvc.perform(bearer(delete(route+"/"+link),tokenA)).andExpect(status().isNoContent());
        for(String suffix:List.of("","/image","/pdf")) mvc.perform(get(guest+suffix)).andExpect(status().isNotFound());
    }

    @Test void rsvpRetriesReturnSameIdAndChangedPayloadConflicts() throws Exception {
        String token=rsvpShare(); enableRsvp();
        String route="/api/v1/public/shares/"+token+"/rsvps", key=UUID.randomUUID().toString();
        String body="{\"guestName\":\"Riya\",\"response\":\"ATTENDING\",\"attendeeCount\":2}";
        String first=mvc.perform(post(route).header("Idempotency-Key",key).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        mvc.perform(post(route).header("Idempotency-Key",key).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(content().json(first));
        mvc.perform(post(route).header("Idempotency-Key",key).contentType("application/json").content(body.replace(":2",":3")))
                .andExpect(status().isConflict());
        mvc.perform(post(route).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        mvc.perform(post(route).header("Idempotency-Key","invalid").contentType("application/json").content(body)).andExpect(status().isBadRequest());
        mvc.perform(bearer(get(rsvpListRoute()+"/summary"),tokenA)).andExpect(jsonPath("$.totalResponses").value(1));
        mvc.perform(rsvpPost(route).contentType("application/json").content(body)).andExpect(status().isCreated());
        mvc.perform(bearer(get(rsvpListRoute()+"/summary"),tokenA)).andExpect(jsonPath("$.totalResponses").value(2));
    }

    @Test void simultaneousRsvpClicksCannotInsertTwoRows() throws Exception {
        String token=rsvpShare(); enableRsvp();
        String route="/api/v1/public/shares/"+token+"/rsvps", key=UUID.randomUUID().toString();
        String body="{\"guestName\":\"Riya\",\"response\":\"ATTENDING\",\"attendeeCount\":2}";
        var barrier=new java.util.concurrent.CyclicBarrier(2);
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var results=new ArrayList<java.util.concurrent.Future<Integer>>();
            for(int attempt=0;attempt<2;attempt++) results.add(executor.submit(()->{
                barrier.await(10,java.util.concurrent.TimeUnit.SECONDS);
                return mvc.perform(post(route).header("Idempotency-Key",key).contentType("application/json").content(body))
                        .andReturn().getResponse().getStatus();
            }));
            for(var result:results) assertTrue(List.of(201,409).contains(result.get(20,java.util.concurrent.TimeUnit.SECONDS)));
        }
        mvc.perform(post(route).header("Idempotency-Key",key).contentType("application/json").content(body)).andExpect(status().isCreated());
        mvc.perform(bearer(get(rsvpListRoute()+"/summary"),tokenA)).andExpect(jsonPath("$.totalResponses").value(1));
    }

    @Test void expiredAndMalformedSharesAreUniformlyInaccessible() throws Exception {
        String route="/api/v1/invitations/"+invitationA+"/share-links";
        mvc.perform(bearer(post(route),tokenA).contentType("application/json").content("{\"expiresAt\":\"2000-01-01T00:00:00Z\"}"))
                .andExpect(status().isBadRequest());
        String response=mvc.perform(bearer(post(route),tokenA)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var created=json.readTree(response); long link=created.get("id").asLong();
        String guest="/api/v1/public/invitations/"+created.get("token").asString();
        tx.executeWithoutResult(status->em.createQuery("update InvitationShareLink s set s.expiresAt=:expiry where s.id=:id")
                .setParameter("expiry",Instant.now().minusSeconds(10)).setParameter("id",link).executeUpdate());
        for(String base:List.of(guest,"/api/v1/public/invitations/malformed","/api/v1/public/invitations/"+"A".repeat(43)))
            for(String suffix:List.of("","/image","/pdf")) mvc.perform(get(base+suffix)).andExpect(status().isNotFound());
    }
    private String registration(String login, String phone) {
        return "{\"login\":\"" + login + "\",\"password\":\"" + password
                + "\",\"displayName\":\"New Customer\",\"phoneNumber\":\"" + phone + "\"}";
    }

    @Test void registrationHashesPasswordsAndCannotClaimExistingCustomer() throws Exception {
        UserAccount account = users.findById(userA).orElseThrow();
        assertEquals(UserAccount.Role.CUSTOMER, account.getRole());
        assertNotEquals(password, account.getPasswordHash());
        assertTrue(passwords.matches(password, account.getPasswordHash()));
        String response = mvc.perform(post("/api/v1/auth/register").contentType("application/json")
                        .content(registration(loginA.toUpperCase(Locale.ROOT), phone())))
                .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
        String legacy = mvc.perform(post("/api/v1/auth/register").contentType("application/json")
                        .content(registration(UUID.randomUUID() + "@example.test", "+" + legacyPhone)))
                .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
        assertEquals(json.readTree(response).get("detail").asString(), json.readTree(legacy).get("detail").asString());
        Long legacyLinks = tx.execute(status -> em.createQuery("select count(u) from UserAccount u where u.customer.id = :id", Long.class)
                .setParameter("id", legacyCustomer).getSingleResult());
        assertEquals(0L, legacyLinks.longValue());
        String body = registration(UUID.randomUUID() + "@example.test", phone());
        mvc.perform(post("/api/v1/auth/register").contentType("application/json")
                .content(body.substring(0, body.length() - 1) + ",\"role\":\"ADMIN\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test void publicRegistrationAndLoginReturnSafeDtosAndValidatedJwt() throws Exception {
        String login = UUID.randomUUID() + "@example.test";
        mvc.perform(post("/api/v1/auth/register").contentType("application/json").content(registration(login, phone())))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        UserAccount account = users.findByLoginIdentifier(login).orElseThrow();
        customerFixtures.add(account.getCustomer().getId());
        String result = mvc.perform(post("/api/v1/auth/login").contentType("application/json")
                        .content("{\"login\":\"" + loginA.toUpperCase(Locale.ROOT) + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900)).andReturn().getResponse().getContentAsString();
        Jwt token = decoder.decode(json.readTree(result).get("accessToken").asString());
        assertEquals(userA.toString(), token.getSubject());
        assertEquals(jwt.issuer(), token.getIssuer().toString());
        assertEquals(List.of(jwt.audience()), token.getAudience());
        assertEquals(900, Duration.between(token.getIssuedAt(), token.getExpiresAt()).getSeconds());
        mvc.perform(bearer(get("/api/v1/me"), tokenA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userA)).andExpect(jsonPath("$.displayName").value("Customer A"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        for (String loginAttempt : List.of(loginA, UUID.randomUUID() + "@example.test")) {
            mvc.perform(post("/api/v1/auth/login").contentType("application/json")
                    .content("{\"login\":\"" + loginAttempt + "\",\"password\":\"incorrect-password\"}"))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.detail").value("Invalid credentials"));
        }
    }

    private String signed(String issuer, String audience, Instant issued, Instant expires, String subject) {
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                JwtClaimsSet.builder().subject(subject).issuer(issuer).audience(List.of(audience))
                        .issuedAt(issued).expiresAt(expires).claim("role", "ADMIN").build())).getTokenValue();
    }

    @Test void rejectsMissingMalformedTamperedExpiredWrongIssuerAndAudienceTokens() throws Exception {
        for (String path : List.of("/api/v1/me", "/api/v1/me/invitations", "/api/v1/invitations",
                "/api/v1/invitations/" + invitationA, "/api/v1/invitations/" + invitationA + "/image",
                "/api/v1/invitations/" + invitationA + "/pdf")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/v1/invitations").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/v1/invitations/" + invitationA).contentType("application/json").content("{\"venue\":\"New\"}"))
                .andExpect(status().isUnauthorized());
        Instant now = Instant.now();
        String[] segments = tokenA.split("\\.");
        String badSignature = segments[2].startsWith("A") ? "B" : "A";
        String unsupportedHeader = Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"alg\":\"none\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String missingAudience = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                JwtClaimsSet.builder().subject(userA.toString()).issuer(jwt.issuer()).issuedAt(now)
                        .expiresAt(now.plusSeconds(60)).build())).getTokenValue();
        for (String token : List.of("malformed", segments[0] + "." + segments[1] + "." + badSignature + segments[2].substring(1),
                unsupportedHeader + "." + segments[1] + ".", missingAudience,
                signed(jwt.issuer(), jwt.audience(), now.minusSeconds(120), now.minusSeconds(1), userA.toString()),
                signed("wrong-issuer", jwt.audience(), now, now.plusSeconds(60), userA.toString()),
                signed(jwt.issuer(), "wrong-audience", now, now.plusSeconds(60), userA.toString()),
                signed(jwt.issuer(), jwt.audience(), now, now.plusSeconds(60), "9223372036854775808"))) {
            mvc.perform(bearer(get("/api/v1/me"), token)).andExpect(status().isUnauthorized());
        }
        tx.executeWithoutResult(status -> em.createQuery("update UserAccount u set u.locked = true where u.id = :id")
                .setParameter("id", userA).executeUpdate());
        mvc.perform(bearer(get("/api/v1/me"), tokenA)).andExpect(status().isUnauthorized());
    }

    @Test void disabledAccountsCannotUseExistingTokensOrLogin() throws Exception {
        tx.executeWithoutResult(status -> em.createQuery("update UserAccount u set u.enabled = false where u.id = :id")
                .setParameter("id", userA).executeUpdate());
        mvc.perform(bearer(get("/api/v1/me"), tokenA)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType("application/json")
                .content("{\"login\":\"" + loginA + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.detail").value("Invalid credentials"));
    }

    @Test void invalidRegistrationAndLoginInputsReturn400() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType("application/json").content("""
                {"login":"invalid","password":"short","displayName":" ","phoneNumber":"123"}
                """)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/auth/login").contentType("application/json")
                .content("{\"login\":\"" + loginA + "\",\"password\":\"" + "x".repeat(100) + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test void listingsAndTotalsAreScopedAndAllCrossCustomerPathsAreDenied() throws Exception {
        for (String path : List.of("/api/v1/invitations", "/api/v1/me/invitations")) {
            mvc.perform(bearer(get(path + "?size=1"), tokenA)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].id").value(invitationA));
            mvc.perform(bearer(get(path + "?size=1"), tokenB)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].id").value(invitationB));
            mvc.perform(bearer(get(path + "?sort=event.customer.id,desc"), tokenA)).andExpect(status().isBadRequest());
        }
        for (String suffix : List.of("", "/image", "/pdf")) {
            mvc.perform(bearer(get("/api/v1/invitations/" + invitationB + suffix), tokenA))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value("Invitation not found"));
        }
        mvc.perform(bearer(patch("/api/v1/invitations/" + invitationB), tokenA)
                .contentType("application/json").content("{\"venue\":\"Stolen\"}"))
                .andExpect(status().isNotFound());
        // No separate regeneration API exists; PATCH is the regeneration path.
        mvc.perform(bearer(get("/api/v1/invitations/9223372036854775807"), tokenA)).andExpect(status().isNotFound());
        mvc.perform(bearer(get("/api/v1/invitations/" + invitationB), tokenB)).andExpect(status().isOk());
    }

    @Test void creationIgnoresClaimedOwnerAndAuthorizedEditingRendersNormally() throws Exception {
        String body = "{\"phoneNumber\":\"" + phoneB + "\",\"customerName\":\"Spoof\",\"customerId\":" + customerB
                + ",\"brideName\":\"Ananya\",\"groomName\":\"Arjun\",\"weddingDate\":\"2099-02-15\","
                + "\"venue\":\"Palace\",\"city\":\"Delhi\",\"templateCode\":\"ROYAL_GOLD\"}";
        String result = mvc.perform(bearer(post("/api/v1/invitations"), tokenA).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("GENERATED"))
                .andReturn().getResponse().getContentAsString();
        long createdId = json.readTree(result).get("invitationId").asLong();
        assertEquals(customerA, tx.execute(status -> em.find(Invitation.class, createdId).getEvent().getCustomer().getId()));
        mvc.perform(bearer(patch("/api/v1/invitations/" + createdId), tokenA).contentType("application/json")
                        .content("{\"venue\":\"Updated Palace\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(createdId))
                .andExpect(jsonPath("$.status").value("GENERATED"));
        mvc.perform(bearer(get("/api/v1/invitations/" + createdId + "/image"), tokenA)).andExpect(status().isOk())
                .andExpect(content().contentType("image/png"));
        mvc.perform(bearer(get("/api/v1/invitations/" + createdId + "/pdf"), tokenB)).andExpect(status().isNotFound());
    }

    @Test void ownDownloadsArePrivateAndCanonicalPathEscapesAreRejected(@TempDir Path outside) throws Exception {
        mvc.perform(bearer(get("/api/v1/invitations/" + invitationA + "/image"), tokenA))
                .andExpect(status().isOk()).andExpect(content().bytes(com.invitemagic.TestAssets.oldPng()))
                .andExpect(header().string("Cache-Control", "private, no-store"));
        mvc.perform(bearer(get("/api/v1/invitations/" + invitationA + "/pdf"), tokenA))
                .andExpect(status().isOk()).andExpect(content().bytes(com.invitemagic.TestAssets.oldPdf()))
                .andExpect(header().string("Cache-Control", "private, no-store"));
        Path escaped = Files.write(outside.resolve("private.png"), new byte[]{42});
        tx.executeWithoutResult(status -> em.find(Invitation.class, invitationA).setPngPath(escaped.toString()));
        mvc.perform(bearer(get("/api/v1/invitations/" + invitationA + "/image"), tokenA))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value("File is not available"));
        tx.executeWithoutResult(status -> em.find(Invitation.class, invitationA).setPdfPath(null));
        mvc.perform(bearer(get("/api/v1/invitations/" + invitationA + "/pdf"), tokenA)).andExpect(status().isNotFound());
    }

    @Test void templateCatalogAndSamplePreviewRemainPublicAndClaimsCannotEscalateRoles() throws Exception {
        mvc.perform(get("/api/v1/templates")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/templates/ROYAL_GOLD/preview")).andExpect(status().isOk())
                .andExpect(content().contentType("image/png"));
        String forgedRole = signed(jwt.issuer(), jwt.audience(), Instant.now(), Instant.now().plusSeconds(60), userA.toString());
        mvc.perform(bearer(get("/api/v1/me"), forgedRole)).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
        mvc.perform(bearer(get("/api/v1/admin"), tokenA)).andExpect(status().isForbidden());
        tx.executeWithoutResult(status -> em.createQuery("update UserAccount u set u.role = :role where u.id = :id")
                .setParameter("role", UserAccount.Role.ADMIN).setParameter("id", userA).executeUpdate());
        // Reserved ADMIN role has no implicit customer-route bypass, even with a previously issued token.
        mvc.perform(bearer(get("/api/v1/invitations"), tokenA)).andExpect(status().isForbidden());
    }
}
