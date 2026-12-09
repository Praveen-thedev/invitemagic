package com.invitemagic.template;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.customer.Customer;
import com.invitemagic.invitation.InvitationRepository;
import com.invitemagic.rendering.SvgTemplateRenderer;
import jakarta.persistence.EntityManager;
import org.apache.pdfbox.Loader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ContextConfiguration(initializers = AuthTestInitializer.class)
class TemplateCatalogIntegrityTests {
    @TempDir static Path storage;
    @DynamicPropertySource static void storage(DynamicPropertyRegistry properties) {
        properties.add("app.storage.location", () -> storage.toString());
    }
    @Autowired WebApplicationContext context;
    @Autowired EntityManager em;
    @Autowired JsonMapper json;
    @Autowired InvitationRepository invitations;
    @Autowired SvgTemplateRenderer renderer;
    @Autowired PlatformTransactionManager manager;
    private MockMvc mvc;
    private TransactionTemplate tx;
    private Long customerId;
    private final List<Long> templateFixtures=new ArrayList<>();

    @BeforeEach void setUp() {
        // Endpoint/renderer integration; real bearer and ownership filters are covered by the auth suite.
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        tx=new TransactionTemplate(manager);
        customerId=tx.execute(status->{
            Customer customer=new Customer(UUID.randomUUID().toString().replace("-", "").substring(0,15));
            em.persist(customer); return customer.getId();
        });
        AuthTestInitializer.authenticate(customerId);
    }

    @AfterEach void clearAuthentication() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        tx.executeWithoutResult(status->{
            em.createQuery("delete from AssetVersion v where v.customerId=:id").setParameter("id",customerId).executeUpdate();
            em.createQuery("delete from GenerationOperation g where g.customerId=:id").setParameter("id",customerId).executeUpdate();
            em.createQuery("delete from Invitation i where i.event.customer.id=:id").setParameter("id",customerId).executeUpdate();
            em.createQuery("delete from WeddingEvent e where e.customer.id=:id").setParameter("id",customerId).executeUpdate();
            em.remove(em.getReference(Customer.class,customerId));
            for(Long id:templateFixtures) em.remove(em.getReference(InvitationTemplate.class,id));
        });
    }

    @Test void everyAdvertisedTemplateProducesRealPreviewPngAndPdf() throws Exception {
        var restored = List.of("BOTANICAL", "ROYAL_MAROON");
        for (String code : restored) {
            if (!em.createQuery("select t.templateCode from InvitationTemplate t", String.class)
                    .getResultList().contains(code)) fixture(code, true);
        }
        var catalog = json.readTree(mvc.perform(get("/api/v1/templates"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertFalse(catalog.isEmpty(), "Expected at least ROYAL_GOLD in the configured catalog");
        boolean goldSeen = false;
        for (var template : catalog) {
            String code = template.get("templateCode").asText();
            goldSeen |= code.equals("ROYAL_GOLD");
            assertTrue(renderer.isTemplateAvailable(code));
            byte[] preview = mvc.perform(get(template.get("previewUrl").asText()))
                    .andExpect(status().isOk()).andExpect(content().contentType("image/png"))
                    .andReturn().getResponse().getContentAsByteArray();
            assertNotNull(ImageIO.read(new ByteArrayInputStream(preview)), code);
            if (restored.contains(code)) {
                byte[] hindi = mvc.perform(get(template.get("previewUrl").asText()).param("language", "hi"))
                        .andExpect(status().isOk()).andExpect(content().contentType("image/png"))
                        .andReturn().getResponse().getContentAsByteArray();
                assertNotNull(ImageIO.read(new ByteArrayInputStream(hindi)), code);
                assertFalse(java.util.Arrays.equals(preview, hindi), code);
            }

            var created = json.readTree(mvc.perform(post("/api/v1/invitations")
                    .contentType("application/json").content(body(code)))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
            byte[] png = mvc.perform(get(created.get("pngUrl").asText())).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsByteArray();
            assertNotNull(ImageIO.read(new ByteArrayInputStream(png)), code);
            byte[] pdf = mvc.perform(get(created.get("pdfUrl").asText())).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsByteArray();
            try (var document = Loader.loadPDF(pdf)) {
                assertEquals(1, document.getNumberOfPages(), code);
            }
        }
        assertTrue(goldSeen, "ROYAL_GOLD must remain advertised and renderable");
        for (String code : restored) assertTrue(catalog.toString().contains('"' + code + '"'), code);
    }

    @Test void unavailableAndInactiveDesignsAreHiddenAndRejectedBeforeCreation() throws Exception {
        String unsupported = fixture(true);
        String inactive = fixture(false);
        String catalog = mvc.perform(get("/api/v1/templates")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        for (String code : List.of(unsupported, inactive, "FLORAL_PASTEL", "DOES_NOT_EXIST")) {
            assertFalse(catalog.contains('"' + code + '"'), code);
            long count = invitations.count();
            long events = em.createQuery("select count(e) from WeddingEvent e", Long.class).getSingleResult();
            mvc.perform(get("/api/v1/templates/{code}/preview", code)).andExpect(status().isBadRequest());
            mvc.perform(post("/api/v1/invitations").contentType("application/json").content(body(code)))
                    .andExpect(status().isBadRequest());
            assertEquals(count, invitations.count());
            assertEquals(events, em.createQuery("select count(e) from WeddingEvent e", Long.class).getSingleResult());
        }
    }

    private String fixture(boolean active) {
        return fixture("TEST_" + UUID.randomUUID(), active);
    }

    private String fixture(String code, boolean active) {
        var template = BeanUtils.instantiateClass(InvitationTemplate.class);
        template.setTemplateCode(code);
        template.setTemplateName(code);
        template.setCategory("WEDDING");
        template.setActive(active);
        tx.executeWithoutResult(status->{em.persist(template); templateFixtures.add(template.getId());});
        return code;
    }

    private String body(String code) throws Exception {
        return json.writeValueAsString(Map.of("brideName", "Ananya & <Family>", "groomName", "Arjun",
                "weddingDate", "2099-02-15", "venue", "Palace", "city", "Delhi", "templateCode", code));
    }
}
