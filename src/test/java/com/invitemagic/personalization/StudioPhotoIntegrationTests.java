package com.invitemagic.personalization;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.auth.AuthService;
import com.invitemagic.auth.dto.LoginRequest;
import com.invitemagic.auth.dto.RegisterRequest;
import com.invitemagic.storage.LocalAssetStore;
import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="app.video.enabled=false")
@ContextConfiguration(initializers=AuthTestInitializer.class)
class StudioPhotoIntegrationTests {
    private static final String BASE="/api/v1/studio/drafts";
    @Autowired WebApplicationContext context;
    @Autowired AuthService auth;
    @Autowired JsonMapper json;
    @Autowired LocalAssetStore disk;
    private MockMvc mvc;

    @BeforeEach void mvc() { mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test void photoIsPrivateIdempotentRevisionScopedAndRemovable() throws Exception {
        String owner=actor(), other=actor();
        String draft=draft(owner), foreign=draft(other);
        UUID key=UUID.randomUUID();
        byte[] png=PersonalizationTests.picture("PNG",Color.PINK);
        mvc.perform(post(draft+"/photos").header("Authorization",owner).header("Idempotency-Key",key)
                .contentType("application/octet-stream").content(png)).andExpect(status().isBadRequest());
        String id=upload(draft,owner,key,png,201).path("id").asString();
        assertEquals(id,upload(draft,owner,key,png,201).path("id").asString());
        upload(draft,owner,key,PersonalizationTests.picture("PNG",Color.BLUE),409);
        upload(draft,other,UUID.randomUUID(),png,404);
        String photo=draft+"/photos/"+id;
        mvc.perform(get(photo)).andExpect(status().isUnauthorized());
        mvc.perform(get(photo).header("Authorization",other)).andExpect(status().isNotFound());
        mvc.perform(get(foreign+"/photos/"+id).header("Authorization",other)).andExpect(status().isNotFound());
        mvc.perform(get("/couple-photos/"+id+".jpg")).andExpect(status().is4xxClientError());
        mvc.perform(get(photo).header("Authorization",owner)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andExpect(content().contentType("image/jpeg"));
        assertTrue(Files.exists(disk.root().resolve("couple-photos").resolve(id+".jpg")));
        var selected=Map.of("version",1,"palette","LAVENDER","font","LORA","monogram","AUTO","photo",id,
                "crop",Map.of("x",530,"y",620,"zoom",1240));
        save(foreign,other,1,selected,404);
        save(draft,owner,1,selected,200);
        save(draft,owner,1,selected,409);
        mvc.perform(delete(photo).header("Authorization",owner)).andExpect(status().isConflict());
        save(draft,owner,2,null,200);
        mvc.perform(delete(photo).header("Authorization",owner)).andExpect(status().isNoContent());
        mvc.perform(get(photo).header("Authorization",owner)).andExpect(status().isNotFound());
        assertFalse(Files.exists(disk.root().resolve("couple-photos").resolve(id+".jpg")));
        upload(draft,owner,key,png,409);
    }

    @Test void boundedDraftQuotaAndDiscardCleanUnusedPhotos() throws Exception {
        String owner=actor(), draft=draft(owner);
        var bytes=PersonalizationTests.picture("PNG",Color.ORANGE);
        var ids=new ArrayList<String>();
        for(int i=0;i<6;i++) ids.add(upload(draft,owner,UUID.randomUUID(),bytes,201).path("id").asString());
        upload(draft,owner,UUID.randomUUID(),bytes,409);
        mvc.perform(delete(draft).param("revision","1").header("Authorization",owner)).andExpect(status().isNoContent());
        for(var id:ids) assertFalse(Files.exists(disk.root().resolve("couple-photos").resolve(id+".jpg")));
        mvc.perform(get(draft+"/photos").header("Authorization",owner)).andExpect(status().isNotFound());
    }

    private JsonNode upload(String draft,String owner,UUID key,byte[] content,int status) throws Exception {
        var response=mvc.perform(post(draft+"/photos").with(request->{request.setRemoteAddr(status==201&&content.length>0?"192.0.2.110":"192.0.2.111");return request;})
                .header("Authorization",owner).header("Idempotency-Key",key).header("X-Photo-Consent","true")
                .contentType("application/octet-stream").content(content)).andExpect(status().is(status)).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    private String draft(String owner) throws Exception {
        String path=BASE+"/"+send(post(BASE),owner,null,201).path("id").asString();
        save(path,owner,0,null,200);
        return path;
    }

    private void save(String path,String owner,long revision,Object settings,int status) throws Exception {
        var payload=new LinkedHashMap<String,Object>(Map.of("format","CARD","cardTemplate","FLORAL_ROMANCE_CARD","cardLanguage","hi",
                "sceneLanguage","hi","captionLanguage","hi","tone","SIMPLE","includeHashtag",false,"events",List.of()));
        if(settings!=null) payload.put("personalization",settings);
        send(put(path),owner,Map.of("revision",revision,"step","personalize","payload",payload),status);
    }

    private JsonNode send(MockHttpServletRequestBuilder request,String owner,Object body,int status) throws Exception {
        request.header("Authorization",owner);
        if(body!=null)request.contentType("application/json").content(json.writeValueAsString(body));
        var response=mvc.perform(request).andReturn().getResponse();
        assertEquals(status,response.getStatus(),()->new String(response.getContentAsByteArray(),StandardCharsets.UTF_8));
        return json.readTree(response.getContentAsByteArray());
    }

    private String actor() {
        String login=UUID.randomUUID()+"@photo.test",password=UUID.randomUUID()+"Aa9!";
        String phone="5"+String.format("%014d",new SecureRandom().nextLong(100000000000000L));
        auth.register(new RegisterRequest(login,password,"Photo fixture",phone));
        return "Bearer "+auth.login(new LoginRequest(login,password)).accessToken();
    }
}
