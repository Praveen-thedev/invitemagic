package com.invitemagic.template;

import com.invitemagic.auth.ClientAddress;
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
        var limiter = new PreviewRateLimiter(PreviewCacheTests.limits(10, 100, 2), time::get,
                new ClientAddress("", "none"));
        assertTrue(limiter.preHandle(request("192.0.2.1"), new MockHttpServletResponse(), null));
        assertTrue(limiter.preHandle(request("192.0.2.1"), new MockHttpServletResponse(), null));
        var denied = new MockHttpServletResponse();
        var spoofed = request("192.0.2.1"); spoofed.removeHeader("X-Forwarded-For"); spoofed.addHeader("X-Forwarded-For", "new-address");
        assertFalse(limiter.preHandle(spoofed, denied, null));
        assertEquals(429, denied.getStatus());
        assertEquals("60", denied.getHeader("Retry-After"));
        assertTrue(limiter.preHandle(request("192.0.2.2"), new MockHttpServletResponse(), null));
        assertFalse(limiter.preHandle(request("192.0.2.3"), new MockHttpServletResponse(), null)); // bounded identities
        time.set(TimeUnit.SECONDS.toNanos(60));
        assertTrue(limiter.preHandle(request("192.0.2.3"), new MockHttpServletResponse(), null));
    }

    @Test void trustedClientsHaveDistinctBudgetsBehindTheSameProxy() throws Exception {
        var limiter = new PreviewRateLimiter(PreviewCacheTests.limits(10, 100, 2), () -> 0L,
                new ClientAddress("10.0.1.2", "none"));
        var first = request("10.0.1.2");
        first.addHeader("X-InviteMagic-Client-IP", "192.0.2.1");
        assertTrue(limiter.preHandle(first, new MockHttpServletResponse(), null));
        assertTrue(limiter.preHandle(first, new MockHttpServletResponse(), null));
        assertFalse(limiter.preHandle(first, new MockHttpServletResponse(), null));
        var second = request("10.0.1.2");
        second.addHeader("X-InviteMagic-Client-IP", "2001:db8::3");
        assertTrue(limiter.preHandle(second, new MockHttpServletResponse(), null));
    }
}
