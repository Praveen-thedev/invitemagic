package com.invitemagic;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ContextConfiguration(initializers=AuthTestInitializer.class)
class FrontendRoutingTests {
    @Autowired WebApplicationContext context;
    @Test void frontendDocumentsArePublicWhileCustomerApisRemainProtected() throws Exception {
        var mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        for(String route:new String[]{"/","/templates","/login","/dashboard","/invitations/1/guests","/i/opaque","/g/opaque"})
            mvc.perform(get(route)).andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
        mvc.perform(get("/api/v1/invitations")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/invitations/1/guests")).andExpect(status().isUnauthorized());
        mvc.perform(get("/app.js")).andExpect(status().isOk());
    }
}
