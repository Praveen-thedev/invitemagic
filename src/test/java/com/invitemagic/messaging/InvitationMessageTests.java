package com.invitemagic.messaging;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.auth.AuthService;
import com.invitemagic.auth.dto.LoginRequest;
import com.invitemagic.auth.dto.RegisterRequest;
import com.invitemagic.auth.UserAccountRepository;
import com.invitemagic.customer.Customer;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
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
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ContextConfiguration(initializers = AuthTestInitializer.class)
class InvitationMessageTests {
    @TempDir static Path assets;
    @DynamicPropertySource static void storage(DynamicPropertyRegistry registry) {
        registry.add("app.storage.location", () -> assets.toString());
    }

    @Autowired WebApplicationContext context;
    @Autowired AuthService auth;
    @Autowired UserAccountRepository users;
    @Autowired InvitationMessageRepository messages;
    @Autowired PlatformTransactionManager transactions;
    @Autowired EntityManager entityManager;
    @Autowired JsonMapper json;
    private MockMvc mvc;
    private Actor owner;
    private Actor other;
    private String invitation;

    private record Actor(Long user, Long customer, String token) {}

    @BeforeEach void createStaticInvitation() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        owner = register();
        var response = send(post("/api/v1/invitations").header("Idempotency-Key", UUID.randomUUID().toString()), owner, """
                {"brideName":"प्रिया & Family","groomName":"Rahul","weddingDate":"2099-02-15",
                 "venue":"क्षेत्र Hall","city":"Delhi","templateCode":"ROYAL_GOLD"}
                """).andExpect(result -> assertNull(result.getResolvedException(),
                () -> String.valueOf(result.getResolvedException())))
                .andExpect(status().isCreated()).andReturn().getResponse();
        invitation = "/api/v1/invitations/" + json.readTree(response.getContentAsByteArray()).get("invitationId").asLong();
    }

    private Actor register() {
        String login = UUID.randomUUID() + "@example.test";
        String password = UUID.randomUUID() + "Aa9!";
        String phone = String.format(Locale.ROOT, "9%014d", new SecureRandom().nextLong(100000000000000L));
        Long user = auth.register(new RegisterRequest(login, password, "Messaging fixture", phone)).id();
        return new Actor(user, users.findById(user).orElseThrow().getCustomer().getId(),
                auth.login(new LoginRequest(login, password)).accessToken());
    }

    @AfterEach void cleanup() {
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            for (var actor : new Actor[]{owner, other}) {
                if (actor == null) continue;
                for (String query : List.of(
                        "delete from InvitationMessage m where m.invitation.id in (select i.id from Invitation i where i.event.customer.id=:customer)",
                        "delete from AssetVersion a where a.customerId=:customer",
                        "delete from GenerationOperation g where g.customerId=:customer",
                        "delete from Invitation i where i.event.customer.id=:customer",
                        "delete from WeddingEvent e where e.customer.id=:customer",
                        "delete from UserAccount u where u.customer.id=:customer")) {
                    entityManager.createQuery(query).setParameter("customer", actor.customer()).executeUpdate();
                }
                entityManager.remove(entityManager.getReference(Customer.class, actor.customer()));
            }
        });
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Actor actor, String body) throws Exception {
        request.header("Authorization", "Bearer " + actor.token());
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(request);
    }

    private byte[] asset(String kind) throws Exception {
        return send(get(invitation + "/" + kind), owner, null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
    }

    @Test void previewIsTransientAndSavingOnlyChangesTheSelectedMessage() throws Exception {
        long before = messages.count();
        byte[] png = asset("image");
        byte[] pdf = asset("pdf");
        send(post(invitation + "/messages/preview"), owner, """
                {"language":"hi","tone":"TRADITIONAL","includeEmojis":true,"story":"Please join us!","hashtag":"शुभविवाह"}
                """).andExpect(status().isOk())
                .andExpect(jsonPath("$.caption").value(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("Rahul और प्रिया & Family"),
                        org.hamcrest.Matchers.containsString("क्षेत्र Hall, Delhi"),
                        org.hamcrest.Matchers.containsString("Please join us!"),
                        org.hamcrest.Matchers.containsString("💌"))))
                .andExpect(jsonPath("$.hashtagSuggestions[0]").value("#Rahulसंगप्रियाFamily"))
                .andExpect(jsonPath("$.hashtag").value("#शुभविवाह"));
        send(post(invitation + "/hashtags/suggestions"), owner, """
                {"language":"hi-Latn"}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.hashtagSuggestions[0]").value("#RahulAurप्रियाFamily"));
        assertEquals(before, messages.count());

        String endpoint = invitation + "/messages/hi";
        send(get(endpoint), owner, null).andExpect(status().isNotFound());
        var written = send(put(endpoint), owner, """
                {"tone":"SIMPLE","caption":"  शुभ विवाह 💌\\r\\nसादर  ","hashtag":"शुभविवाह"}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.createdAt").isNotEmpty()).andExpect(jsonPath("$.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.caption").value("शुभ विवाह 💌\nसादर"))
                .andExpect(jsonPath("$.shareText").value("शुभ विवाह 💌\nसादर\n\n#शुभविवाह"))
                .andExpect(jsonPath("$.hashtag").value("#शुभविवाह")).andReturn().getResponse().getContentAsByteArray();
        var reread = send(get(endpoint), owner, null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertEquals(json.readTree(written), json.readTree(reread));
        send(put(endpoint), owner, """
                {"tone":"ROYAL","caption":"सादर #शुभविवाह","hashtag":"#शुभविवाह","version":0}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.shareText").value("सादर #शुभविवाह"));
        send(put(endpoint), owner, """
                {"tone":"SIMPLE","caption":"Stale","version":0}
                """).andExpect(status().isConflict());
        send(put(invitation + "/messages/en"), owner, """
                {"tone":"SIMPLE","caption":"An independent English caption."}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.language").value("en"));
        send(get(endpoint), owner, null).andExpect(jsonPath("$.caption").value("सादर #शुभविवाह"));
        assertEquals(before + 2, messages.count());
        assertArrayEquals(png, asset("image"));
        assertArrayEquals(pdf, asset("pdf"));
    }

    @Test void allRoutesCheckOwnershipAndReturnStandardValidationErrors() throws Exception {
        other = register();
        String saved = invitation + "/messages/en";
        String preview = invitation + "/messages/preview";
        String suggestions = invitation + "/hashtags/suggestions";
        String body = "{\"tone\":\"SIMPLE\",\"caption\":\"Hello\"}";
        mvc.perform(get(saved)).andExpect(status().isUnauthorized());
        send(get(saved), other, null).andExpect(status().isNotFound());
        send(put(saved), other, body).andExpect(status().isNotFound());
        send(post(preview), other, "{\"language\":\"en\",\"tone\":\"SIMPLE\"}").andExpect(status().isNotFound());
        send(post(suggestions), other, "{\"language\":\"en\"}").andExpect(status().isNotFound());
        send(put("/api/v1/invitations/999999999/messages/en"), owner, body).andExpect(status().isNotFound());
        send(get(invitation + "/messages/fr"), owner, null).andExpect(status().isBadRequest());
        send(post(preview).header("Accept-Language", "hi-IN"), owner, """
                {"language":"en","tone":"INVALID"}
                """).andExpect(status().isBadRequest())
                .andExpect(content().encoding(StandardCharsets.UTF_8))
                .andExpect(jsonPath("$.detail").value("संदेश की यह शैली उपलब्ध नहीं है।"));
        send(post(suggestions), owner, "{\"language\":\"HI\"}").andExpect(status().isBadRequest());
        send(put(saved), owner, "{\"tone\":\"SIMPLE\",\"caption\":\" \"}").andExpect(status().isBadRequest());
        send(put(saved), owner, "{\"tone\":\"SIMPLE\",\"caption\":\"OK\",\"hashtag\":\"##bad\"}").andExpect(status().isBadRequest());
        send(put(saved), owner, "{\"tone\":\"SIMPLE\",\"caption\":\"OK\",\"version\":-1}").andExpect(status().isBadRequest());
    }

    @Test void concurrentCreatesAndUpdatesHaveOneWinner() throws Exception {
        String endpoint = invitation + "/messages/hi-Latn";
        assertEquals(List.of(200, 409), race(endpoint, ""));
        send(get(endpoint), owner, null).andExpect(jsonPath("$.version").value(0));
        assertEquals(List.of(200, 409), race(endpoint, ",\"version\":0"));
        send(get(endpoint), owner, null).andExpect(jsonPath("$.version").value(1));
    }

    private List<Integer> race(String endpoint, String version) throws Exception {
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> {
                assertTrue(start.await(5, TimeUnit.SECONDS));
                return putStatus(endpoint, version.isEmpty() ? "One" : "Updated one", version);
            });
            var second = pool.submit(() -> {
                assertTrue(start.await(5, TimeUnit.SECONDS));
                return putStatus(endpoint, version.isEmpty() ? "Two" : "Updated two", version);
            });
            start.countDown();
            return List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)).stream().sorted().toList();
        }
    }

    private int putStatus(String endpoint, String caption, String version) throws Exception {
        return send(put(endpoint), owner, "{\"tone\":\"SIMPLE\",\"caption\":\"" + caption + "\"" + version + "}")
                .andReturn().getResponse().getStatus();
    }
}
