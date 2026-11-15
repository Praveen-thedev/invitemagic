package com.invitemagic.template;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class PreviewRateLimiterTests {
    private MockHttpServletRequest request(String address) {
        var request = new MockHttpServletRequest("GET", "/api/v1/templates/ROYAL_GOLD/preview");
        request.setRemoteAddr(address);
        request.addHeader("X-Forwarded-For", "same-untrusted-value");
        return request;
    }

    @Test void identitiesAreSeparateHeadersCannotBypassAndStateExpires() throws Exception {
        AtomicLong time = new AtomicLong();
        var limiter = new PreviewRateLimiter(PreviewCacheTests.limits(10, 100, 2), time::get);
        assertTrue(limiter.preHandle(request("a"), new MockHttpServletResponse(), null));
        assertTrue(limiter.preHandle(request("a"), new MockHttpServletResponse(), null));
        var denied = new MockHttpServletResponse();
        var spoofed = request("a"); spoofed.removeHeader("X-Forwarded-For"); spoofed.addHeader("X-Forwarded-For", "new-address");
        assertFalse(limiter.preHandle(spoofed, denied, null));
        assertEquals(429, denied.getStatus());
        assertEquals("60", denied.getHeader("Retry-After"));
        assertTrue(limiter.preHandle(request("b"), new MockHttpServletResponse(), null));
        assertFalse(limiter.preHandle(request("c"), new MockHttpServletResponse(), null)); // bounded identities
        time.set(TimeUnit.SECONDS.toNanos(60));
        assertTrue(limiter.preHandle(request("c"), new MockHttpServletResponse(), null));
    }
}
