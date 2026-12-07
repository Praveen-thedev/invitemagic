package com.invitemagic.studio;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.auth.AuthService;
import com.invitemagic.auth.UserAccountRepository;
import com.invitemagic.auth.dto.LoginRequest;
import com.invitemagic.auth.dto.RegisterRequest;
import com.invitemagic.invitation.generation.InvitationGenerationService;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static com.invitemagic.studio.StudioDraft.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="app.video.enabled=false")
@ContextConfiguration(initializers=AuthTestInitializer.class)
class StudioIntegrationTests {
    private static final String BASE="/api/v1/studio/drafts";
    @Autowired WebApplicationContext context;
    @Autowired AuthService auth;
    @Autowired UserAccountRepository accounts;
    @Autowired JsonMapper json;
    @Autowired JdbcTemplate db;
    @Autowired StudioDraftStore drafts;
    @Autowired InvitationGenerationService generation;
    private MockMvc mvc;
    private record Actor(long owner,String bearer) {}

    @BeforeEach void setup() { mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test void ownerOnlyStrictBoundedDraftsAndVersionedDiscard() throws Exception {
        var owner=actor();
        var other=actor();
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        String path=create(owner);
        mvc.perform(get(path).header("Authorization",other.bearer())).andExpect(status().isNotFound());
        mvc.perform(put(path).header("Authorization",owner.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"revision\":0,\"step\":\"review\",\"payload\":{},\"ownerId\":7}")).andExpect(status().isBadRequest());
        mvc.perform(put(path).header("Authorization",owner.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content(" ".repeat(96*1024+1))).andExpect(status().isBadRequest());
        save(owner,path,0,payload(Format.CARD));
        send(put(path),owner,new Save(0L,"review",payload(Format.CARD)),409);
        mvc.perform(delete(path).param("revision","0").header("Authorization",owner.bearer())).andExpect(status().isConflict());
        mvc.perform(delete(path).param("revision","1").header("Authorization",owner.bearer())).andExpect(status().isNoContent());
        mvc.perform(get(path).header("Authorization",owner.bearer())).andExpect(status().isNotFound());
    }

    @Test void previewIsPrivateAndSideEffectFreeAndConcurrentGenerationHasOneOutcome() throws Exception {
        var owner=actor();
        String path=create(owner);
        save(owner,path,0,payload(Format.CARD));
        assertEquals(0,count(owner));
        var reviewed=send(post(path+"/preview"),owner,new Revision(1L),200);
        String fingerprint=reviewed.get("fingerprint").asString();
        mvc.perform(get(path+"/preview/card").param("fingerprint",fingerprint).header("Authorization",owner.bearer()))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string("Cache-Control","private, no-store"));
        assertEquals(0,count(owner));
        mvc.perform(get(path+"/preview/card").param("fingerprint",fingerprint).header("Authorization",actor().bearer()))
                .andExpect(status().isNotFound());
        String key=UUID.randomUUID().toString();
        try(var pool=Executors.newFixedThreadPool(2)) {
            var left=pool.submit(()->submit(owner,path,key,new Submit(1L,fingerprint),202));
            var right=pool.submit(()->submit(owner,path,key,new Submit(1L,fingerprint),202));
            left.get(30,TimeUnit.SECONDS);
            right.get(30,TimeUnit.SECONDS);
        }
        var result=submit(owner,path,key,new Submit(1L,fingerprint),202);
        assertEquals("SUBMITTED",result.get("status").asString());
        assertEquals(1,count(owner));
        long invitation=result.get("invitationId").asLong();
        assertEquals(1,db.queryForObject("""
            SELECT COUNT(*) FROM wedding_ceremonies c JOIN invitations i ON i.event_id=c.wedding_event_id
            WHERE i.id=?
            """,Integer.class,invitation));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM invitation_messages WHERE invitation_id=?",Integer.class,invitation));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM invitation_share_links WHERE invitation_id=?",Integer.class,invitation));
        submit(owner,path,UUID.randomUUID().toString(),new Submit(1L,fingerprint),409);
    }

    @Test void disabledVideoLeavesBundleEditableAndStaleReviewCannotSubmit() throws Exception {
        var owner=actor();
        String path=create(owner);
        save(owner,path,0,payload(Format.BOTH));
        var reviewed=send(post(path+"/preview"),owner,new Revision(1L),200);
        assertFalse(reviewed.get("rendererAvailable").asBoolean());
        assertTrue(reviewed.get("storyboard").get("scenes").size()>0);
        String fp=reviewed.get("fingerprint").asString();
        submit(owner,path,UUID.randomUUID().toString(),new Submit(1L,fp),503);
        save(owner,path,1,payload(Format.CARD));
        submit(owner,path,UUID.randomUUID().toString(),new Submit(1L,fp),409);
        assertEquals(0,count(owner));
    }

    @Test void resumeAfterCardPublicationAttachesTheExistingCard() throws Exception {
        var owner=actor();
        String path=create(owner);
        Payload payload=payload(Format.CARD);
        save(owner,path,0,payload);
        var reviewed=send(post(path+"/preview"),owner,new Revision(1L),200);
        UUID id=UUID.fromString(path.substring(BASE.length()+1));
        AuthTestInitializer.authenticate(owner.owner());
        long invitation;
        try {
            drafts.accept(id,new Submit(1L,reviewed.get("fingerprint").asString()),UUID.randomUUID());
            var key=UUID.nameUUIDFromBytes(("studio:card:v1:"+id).getBytes(StandardCharsets.UTF_8)).toString();
            invitation=generation.create(payload.card(),key).invitationId();
        } finally { SecurityContextHolder.clearContext(); }
        var resumed=send(post(path+"/operation"),owner,null,202);
        assertEquals(invitation,resumed.get("invitationId").asLong());
        assertEquals("SUBMITTED",resumed.get("status").asString());
        assertEquals(1,count(owner));
    }

    private JsonNode submit(Actor owner,String path,String key,Submit submit,int status) throws Exception {
        return send(post(path+"/finalize").header("Idempotency-Key",key),owner,submit,status);
    }
    private String create(Actor owner) throws Exception { return BASE+"/"+send(post(BASE),owner,null,201).get("id").asString(); }
    private void save(Actor owner,String path,long revision,Payload value) throws Exception {
        send(put(path),owner,new Save(revision,"review",value),200);
    }
    private JsonNode send(MockHttpServletRequestBuilder request,Actor owner,Object body,int status) throws Exception {
        request.header("Authorization",owner.bearer());
        if(body!=null)request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        var response=mvc.perform(request).andExpect(status().is(status)).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }
    private int count(Actor actor) {
        return db.queryForObject("SELECT COUNT(*) FROM invitation_generation_operations WHERE customer_id=?",Integer.class,actor.owner());
    }
    private Actor actor() {
        String login=UUID.randomUUID()+"@example.test";
        String password=UUID.randomUUID()+"Aa9!";
        String phone="8"+String.format(java.util.Locale.ROOT,"%09d",new SecureRandom().nextInt(1_000_000_000));
        auth.register(new RegisterRequest(login,password,"Studio Test",phone));
        var account=accounts.findByLoginIdentifier(login).orElseThrow();
        return new Actor(account.getCustomer().getId(),"Bearer "+auth.login(new LoginRequest(login,password)).accessToken());
    }
    private static Payload payload(Format format) {
        return new Payload(format,"ROYAL_GOLD","ROYAL_PALACE_01",1,"अनाया","Kabir",LocalDate.of(2099,2,15),
                "Surya Palace","Jaipur","hi","hi",List.of(new Event(UUID.randomUUID(),
                com.invitemagic.event.ceremony.CeremonyType.HALDI,"Garden Haldi",LocalDate.of(2099,2,14),
                "17:00","18:00","Garden",null)),"hi-Latn","SIMPLE",null,"#AnayaAndKabir",true,
                "Shubh Vivaah","PALACE_DUSK_V1");
    }
}
