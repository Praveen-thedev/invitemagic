package com.invitemagic.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;

class AuthRequestFilterTests {
    @Test void rsvpBodySizeAndRepeatedPostsAreBounded() throws Exception {
        AuthRequestFilter filter=new AuthRequestFilter(Clock.fixed(Instant.now(),ZoneOffset.UTC),2);
        for(int i=0;i<3;i++) {
            var request=new MockHttpServletRequest("POST","/api/v1/public/shares/opaque/rsvps");
            request.setRemoteAddr("127.0.0.1"); request.setContent("{}".getBytes());
            var response=new MockHttpServletResponse(); filter.doFilter(request,response,new MockFilterChain());
            assertEquals(i<2?200:429,response.getStatus());
        }
        var large=new MockHttpServletRequest("POST","/api/v1/public/shares/other/rsvps");
        large.setRemoteAddr("127.0.0.2"); large.setContent(new byte[8193]);
        var response=new MockHttpServletResponse(); filter.doFilter(large,response,new MockFilterChain());
        assertEquals(413,response.getStatus());
    }
    @Test void limitsAuthAttemptsWithoutTrustingForwardedHeadersAndLeavesTemplatesPublic() throws Exception {
        AuthRequestFilter filter = new AuthRequestFilter(Clock.fixed(Instant.now(), ZoneOffset.UTC), 2);
        for (int attempt = 0; attempt < 3; attempt++) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
            request.setRemoteAddr("127.0.0.1");
            request.addHeader("X-Forwarded-For", "different-" + attempt);
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, new MockFilterChain());
            assertEquals(attempt < 2 ? 200 : 429, response.getStatus());
            assertEquals("private, no-store", response.getHeader("Cache-Control"));
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/templates"), response, new MockFilterChain());
        assertNull(response.getHeader("Cache-Control"));
    }
}
