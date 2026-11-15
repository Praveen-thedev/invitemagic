package com.invitemagic;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ContextConfiguration(initializers = AuthTestInitializer.class)
class FrontendTests {
    @Autowired WebApplicationContext context;

    @Test void frontendIsPublicAndInvitationApiStaysProtected() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
        mvc.perform(get("/index.html")).andExpect(status().isOk()).andExpect(content().string(containsString("InviteMagic")));
        mvc.perform(get("/app.js")).andExpect(status().isOk()).andExpect(header().string("Content-Type",containsString("javascript")));
        mvc.perform(get("/app.css")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/invitations")).andExpect(status().isUnauthorized());
    }
}
