package com.invitemagic.cinematic;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.auth.AuthService;
import com.invitemagic.auth.UserAccountRepository;
import com.invitemagic.auth.dto.LoginRequest;
import com.invitemagic.auth.dto.RegisterRequest;
import com.invitemagic.customer.Customer;
import jakarta.persistence.EntityManager;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ContextConfiguration(initializers = AuthTestInitializer.class)
class CinematicApiTests {
    @TempDir static Path assets;
    @DynamicPropertySource static void storage(DynamicPropertyRegistry registry) {
        registry.add("app.storage.location",assets::toString);
    }

    @Autowired WebApplicationContext context;
    @Autowired AuthService auth;
    @Autowired UserAccountRepository users;
    @Autowired PlatformTransactionManager transactions;
    @Autowired EntityManager entityManager;
    @Autowired JsonMapper json;
    private MockMvc mvc;
    private Actor owner;
    private Actor other;
    private String invitation;
    private record Actor(long customer, String token) {}

    @BeforeEach void setup() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        owner = actor();
        var created = send(post("/api/v1/invitations").header("Idempotency-Key",UUID.randomUUID().toString()),owner,Map.of(
                "brideName","प्रिया","groomName","Kabir","weddingDate","2099-02-15",
                "venue","Palace <Chowk>","city","Jaipur","templateCode","ROYAL_GOLD")).andExpect(status().isCreated());
        invitation = "/api/v1/invitations/"+read(created).get("invitationId").asLong();
    }

    @AfterEach void cleanup() {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            for (Actor actor : new Actor[]{owner,other}) {
                if (actor == null) continue;
                for (String statement : List.of(
                        "delete from InvitationShareLink s where s.invitation.id in (select i.id from Invitation i where i.event.customer.id=:customer)",
                        "delete from InvitationMessage m where m.invitation.id in (select i.id from Invitation i where i.event.customer.id=:customer)",
                        "delete from WeddingCeremony c where c.wedding.id in (select w.id from WeddingEvent w where w.customer.id=:customer)",
                        "delete from AssetVersion a where a.customerId=:customer",
                        "delete from GenerationOperation g where g.customerId=:customer",
                        "delete from Invitation i where i.event.customer.id=:customer",
                        "delete from WeddingEvent w where w.customer.id=:customer",
                        "delete from UserAccount u where u.customer.id=:customer")) {
                    entityManager.createQuery(statement).setParameter("customer",actor.customer()).executeUpdate();
                }
                entityManager.remove(entityManager.getReference(Customer.class,actor.customer()));
            }
        });
    }

    @Test void securesCatalogAndPreviewsAndValidatesInputs() throws Exception {
        String catalog = "/api/v1/cinematic/templates";
        mvc.perform(get(catalog)).andExpect(status().isUnauthorized());
        mvc.perform(post(invitation+"/cinematic/storyboard")).andExpect(status().isUnauthorized());
        other = actor();
        send(get(catalog),owner,null).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control",containsString("no-store")))
                .andExpect(jsonPath("$[0].templateCode").value("ROYAL_PALACE_01"))
                .andExpect(jsonPath("$[0].assets").doesNotExist());
        var valid = options("hi",null,true,null,"<svg> आपके साथ");
        send(post(invitation+"/cinematic/storyboard"),other,valid).andExpect(status().isNotFound());
        var floor = storyboard(valid);
        var request = new StoryboardDtos.PreviewRequest(valid,revision(floor));
        mvc.perform(post(invitation+"/cinematic/scenes/opening/preview")).andExpect(status().isUnauthorized());
        send(post(invitation+"/cinematic/scenes/opening/preview"),other,request).andExpect(status().isNotFound());
        send(post(invitation+"/cinematic/scenes/missing/preview"),owner,request).andExpect(status().isNotFound());
        send(post(invitation+"/cinematic/storyboard").header("Accept-Language","hi"),owner,options("de",null,false,null,null))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("सिनेमाई दृश्यों की यह भाषा उपलब्ध नहीं है"));
        send(post(invitation+"/cinematic/storyboard"),owner,options("en",List.of(100L),false,null,null)).andExpect(status().isBadRequest());
        send(post(invitation+"/cinematic/storyboard"),owner,options("en",null,false,"Private",null)).andExpect(status().isBadRequest());
        send(post(invitation+"/cinematic/storyboard"),owner,options("en",null,true,"</svg>",null)).andExpect(status().isBadRequest());
        send(post(invitation+"/cinematic/storyboard"),owner,options("en",null,false,null,"A".repeat(151))).andExpect(status().isBadRequest());
        send(post(invitation+"/cinematic/storyboard"),owner,options("en",null,false,null,"A".repeat(70_000)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("Cinematic request is too large"));

        byte[] png = send(post(invitation+"/cinematic/scenes/closing/preview"),owner,request)
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string("Cache-Control",containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options","nosniff"))
                .andExpect(header().string("Referrer-Policy","no-referrer")).andReturn().getResponse().getContentAsByteArray();
        var image = ImageIO.read(new ByteArrayInputStream(png));
        assertEquals(576,image.getWidth());
        assertEquals(1024,image.getHeight());
    }

    @Test void stableSnapshotPreservesExistingAssetsMessageScheduleAndPublicShare() throws Exception {
        byte[] png = asset("image");
        byte[] pdf = asset("pdf");
        var messageBefore = read(saveMessage("Join us for a celebration",null));
        var share = read(send(post(invitation+"/share-links"),owner,Map.of()).andExpect(status().isCreated()));
        var schedule = read(addCeremony(0,"HALDI","Morning Haldi"));
        var options = options("en",null,true,null,"Thank you");
        var storyboard = storyboard(options);
        assertEquals(storyboard,storyboard(options));
        assertEquals(5,storyboard.get("scenes").size());
        assertEquals(4,storyboard(options("en",List.of(),true,null,"Thank you")).get("scenes").size());
        assertNotEquals(revision(storyboard),revision(storyboard(options("hi",null,true,null,"Thank you"))));
        assertNotEquals(revision(storyboard),revision(storyboard(options("en",null,true,"Override","Thank you"))));
        long id = schedule.get("ceremonies").get(0).get("id").asLong();
        assertEquals("ceremony-"+id,storyboard.get("scenes").get(2).get("sceneKey").asText());
        assertFalse(storyboard.toString().contains("Join us for a celebration"));

        preview(options,storyboard,"opening").andExpect(status().isOk());
        assertArrayEquals(png,asset("image"));
        assertArrayEquals(pdf,asset("pdf"));
        assertEquals(messageBefore,read(send(get(invitation+"/messages/hi-Latn"),owner,null).andExpect(status().isOk())));
        assertEquals(schedule,read(send(get(invitation+"/ceremonies"),owner,null).andExpect(status().isOk())));
        mvc.perform(get("/api/v1/public/invitations/"+share.get("token").asText())).andExpect(status().isOk())
                .andExpect(jsonPath("$.ceremonies").doesNotExist()).andExpect(jsonPath("$.snapshotFingerprint").doesNotExist());

        saveMessage("Changed caption only",0L).andExpect(status().isOk());
        preview(options,storyboard,"opening").andExpect(status().isConflict());
        var newStory = storyboard(options);
        assertNotEquals(revision(storyboard),revision(newStory));
        var gate = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var changed = pool.submit(() -> {
                gate.await();
                return read(addCeremony(1,"WEDDING","Evening Wedding"));
            });
            var reader = pool.submit(() -> {
                gate.await();
                return storyboard(options);
            });
            gate.countDown();
            long weddingId = changed.get(20,TimeUnit.SECONDS).get("ceremonies").get(1).get("id").asLong();
            var after = storyboard(options);
            var during = reader.get(20,TimeUnit.SECONDS);
            assertTrue(during.equals(newStory) || during.equals(after));
            assertEquals(storyboard(options("en",List.of(id,weddingId),true,null,"Thank you")),
                    storyboard(options("en",List.of(weddingId,id),true,null,"Thank you")));
        }
        preview(options,newStory,"opening").andExpect(status().isConflict());
        assertFalse(storyboard(options).get("scenes").values().stream()
                .anyMatch(scene -> "PRIMARY_WEDDING".equals(scene.get("kind").asText())));
    }

    @Test void cardEditAndStoryboardsRaceWithoutHoldingRenderLocks() throws Exception {
        var options = options("en",null,false,null,null);
        var before = storyboard(options);
        var gate = new CountDownLatch(1);
        try (var callers = Executors.newFixedThreadPool(2)) {
            var edit = callers.submit(() -> {
                gate.await();
                return send(patch(invitation),owner,Map.of("brideName","Meera","venue","Garden Court"))
                        .andReturn().getResponse().getStatus();
            });
            var read = callers.submit(() -> {
                gate.await();
                return storyboard(options);
            });
            gate.countDown();
            assertEquals(200,edit.get(30,TimeUnit.SECONDS));
            var during = read.get(30,TimeUnit.SECONDS);
            var after = storyboard(options);
            assertNotEquals(revision(before),revision(after));
            assertTrue(during.equals(before) || during.equals(after));
            preview(options,before,"opening").andExpect(status().isConflict());
            preview(options,after,"couple").andExpect(status().isOk());
        }
    }

    private Actor actor() {
        String login = UUID.randomUUID()+"@example.test";
        String password = UUID.randomUUID()+"Aa9!";
        String phone = String.format(Locale.ROOT,"9%014d",new SecureRandom().nextLong(100000000000000L));
        long user = auth.register(new RegisterRequest(login,password,"Cinema fixture",phone)).id();
        return new Actor(users.findById(user).orElseThrow().getCustomer().getId(),
                auth.login(new LoginRequest(login,password)).accessToken());
    }

    private static StoryboardDtos.Options options(String locale,List<Long> selection,boolean hash,String override,String closing) {
        return new StoryboardDtos.Options("ROYAL_PALACE_01",1,locale,selection,hash,"hi-Latn",override,closing);
    }

    private JsonNode storyboard(StoryboardDtos.Options options) throws Exception {
        return read(send(post(invitation+"/cinematic/storyboard"),owner,options).andExpect(status().isOk()));
    }

    private ResultActions preview(StoryboardDtos.Options options,JsonNode storyboard,String scene) throws Exception {
        return send(post(invitation+"/cinematic/scenes/"+scene+"/preview"),owner,
                new StoryboardDtos.PreviewRequest(options,revision(storyboard)));
    }

    private ResultActions addCeremony(int token,String type,String title) throws Exception {
        return send(post(invitation+"/ceremonies"),owner,Map.of("scheduleVersion",token,"ceremonyType",type,
                "title",title,"ceremonyDate","2099-02-14","mapUrl","https://example.test/hidden")).andExpect(status().isCreated());
    }

    private ResultActions saveMessage(String caption,Long version) throws Exception {
        var body = new java.util.HashMap<String,Object>();
        body.put("tone","SIMPLE");
        body.put("caption",caption);
        body.put("hashtag","#Shaadi");
        if (version!=null) body.put("version",version);
        return send(put(invitation+"/messages/hi-Latn"),owner,body).andExpect(status().isOk());
    }

    private byte[] asset(String name) throws Exception {
        return send(get(invitation+"/"+name),owner,null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
    }

    private ResultActions send(MockHttpServletRequestBuilder request,Actor actor,Object body) throws Exception {
        request.header("Authorization","Bearer "+actor.token());
        if (body!=null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        return mvc.perform(request);
    }

    private JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    private static String revision(JsonNode storyboard) { return storyboard.get("snapshotFingerprint").asText(); }
}
