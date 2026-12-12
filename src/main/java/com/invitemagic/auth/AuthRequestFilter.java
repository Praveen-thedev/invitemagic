package com.invitemagic.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

/** Single-instance IP limiter. Forwarded headers are deliberately not trusted here. */
final class AuthRequestFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(AuthRequestFilter.class);
    private final Map<String, Window> windows = new HashMap<>();
    private final Clock clock;
    private final int limit;
    private record Window(long start, int attempts) {}

    AuthRequestFilter() { this(Clock.systemUTC(), 20); }
    AuthRequestFilter(Clock clock, int limit) { this.clock = clock; this.limit = limit; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getServletPath();
        if (path.isEmpty()) path = request.getRequestURI().substring(request.getContextPath().length());
        boolean publicTemplate = request.getMethod().equals("GET")
                && (path.equals("/api/v1/templates") || path.matches("/api/v1/templates/[^/]+/preview"));
        if (!publicTemplate) response.setHeader("Cache-Control", "private, no-store");
        if (request.getMethod().equals("GET") && path.matches("/checkout/[^/]+")) {
            response.setHeader("Referrer-Policy","no-referrer");
            response.setHeader("Content-Security-Policy","default-src 'self'; script-src 'self' https://checkout.razorpay.com; "
                    + "style-src 'self'; frame-src https://api.razorpay.com https://checkout.razorpay.com; "
                    + "img-src 'self' data: blob:; connect-src 'self' https://api.razorpay.com https://checkout.razorpay.com; "
                    + "base-uri 'none'; frame-ancestors 'none'; form-action 'self'");
        }
        if(request.getMethod().equals("POST") && path.matches("/api/v1/(orders(?:/[^/]+/verify)?|webhooks/razorpay)")
                && !allow("billing:"+(path.startsWith("/api/v1/webhooks/")?"webhook:":"owner:")+request.getRemoteAddr(),
                    path.startsWith("/api/v1/webhooks/")?180:24)) {
            response.setHeader("Retry-After","60");
            SecurityResponses.write(request,response,429,"Too many requests; retry later");
            return;
        }
        boolean publicWedding = path.startsWith("/api/v1/public/weddings/") || path.startsWith("/w/");
        boolean ownerWedding = path.matches("/api/v1/invitations/[^/]+/microsite(?:/.*)?");
        if (publicWedding || ownerWedding) {
            response.setHeader("X-Robots-Tag", "noindex, nofollow");
            response.setHeader("Referrer-Policy", "no-referrer");
            response.setHeader("X-Content-Type-Options", "nosniff");
            if (!ownerWedding) response.setHeader("Content-Security-Policy", "default-src 'none'; script-src 'self'; "
                    + "style-src 'self'; img-src 'self' blob:; media-src 'self'; font-src 'self'; connect-src 'self'; "
                    + "base-uri 'none'; frame-ancestors 'none'; form-action 'self'");
            if ((publicWedding || ownerWedding) && !allow((publicWedding ? "wedding-public:" : "wedding-owner:") + request.getRemoteAddr(), 60)) {
                response.setHeader("Retry-After", "60");
                SecurityResponses.write(request, response, 429, "Too many requests; retry later");
                return;
            }
        }
        if (path.matches("/api/v1/public/shares/[^/]+/rsvps") || path.matches("/api/v1/public/guests/[^/]+/rsvp")) {
            response.setHeader("Referrer-Policy", "no-referrer");
            response.setHeader("X-Content-Type-Options", "nosniff");
            if(request.getMethod().equals("POST")) {
                String digest;
                try { digest=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(path.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
                catch(java.security.NoSuchAlgorithmException e) { throw new ServletException("Hash unavailable"); }
                if(!allow("rsvp-ip:"+request.getRemoteAddr()) || !allow("rsvp-token:"+digest)) {
                    response.setHeader("Retry-After","60");
                    SecurityResponses.write(request, response,429,"Too many RSVP submissions; retry later"); return;
                }
                byte[] body=request.getInputStream().readNBytes(8193);
                if(body.length>8192) { SecurityResponses.write(request, response,413,"RSVP request too large"); return; }
                final var input=new java.io.ByteArrayInputStream(body);
                request=new jakarta.servlet.http.HttpServletRequestWrapper(request) {
                    @Override public jakarta.servlet.ServletInputStream getInputStream() {
                        return new jakarta.servlet.ServletInputStream() {
                            public int read() { return input.read(); }
                            public boolean isFinished() { return input.available()==0; }
                            public boolean isReady() { return true; }
                            public void setReadListener(jakarta.servlet.ReadListener listener) { throw new UnsupportedOperationException(); }
                        };
                    }
                };
            }
        }
        if (path.startsWith("/api/v1/public/invitations/") || path.startsWith("/api/v1/public/guests/") || path.startsWith("/i/") || path.startsWith("/g/") || path.contains("/share-links")) {
            response.setHeader("Referrer-Policy", "no-referrer");
            response.setHeader("X-Content-Type-Options", "nosniff");
        }
        if ((path.startsWith("/api/v1/public/invitations/") || path.startsWith("/api/v1/public/guests/")) && !allow("share:" + request.getRemoteAddr())) {
            response.setHeader("Retry-After", "60");
            SecurityResponses.write(request, response, 429, "Too many requests; retry later");
            return;
        }
        if (request.getMethod().equals("POST") && (path.matches("/api/v1/invitations/[^/]+/cinematic/videos")
                || path.matches("/api/v1/studio/drafts/[^/]+/(finalize|operation)"))
                && !allow("video:" + request.getRemoteAddr())) {
            response.setHeader("Retry-After","60");
            SecurityResponses.write(request,response,429,"Too many requests; retry later");
            return;
        }
        if(path.matches("/api/v1/studio/drafts/[^/]+/preview(?:/.*)?") && !allow("studio-preview:"+request.getRemoteAddr())) {
            response.setHeader("Retry-After","60");
            SecurityResponses.write(request,response,429,"Too many preview requests; retry later");
            return;
        }
        if(request.getMethod().equals("POST") && path.matches("/api/v1/studio/drafts/[^/]+/photos")
                && !allow("studio-photo:"+request.getRemoteAddr(),12)) {
            response.setHeader("Retry-After","60");
            SecurityResponses.write(request,response,429,"Too many requests; retry later");
            return;
        }
        if (request.getMethod().equals("POST")
                && (path.equals("/api/v1/auth/register") || path.equals("/api/v1/auth/login"))
                && !allow(request.getRemoteAddr())) {
            log.warn("event=auth_rate_limited");
            response.setHeader("Retry-After", "60");
            SecurityResponses.write(request, response, 429, "Too many authentication attempts; retry later");
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean allow(String address) { return allow(address, limit); }

    private synchronized boolean allow(String address, int allowance) {
        long now = clock.millis();
        windows.entrySet().removeIf(entry -> now - entry.getValue().start() >= 60_000);
        Window window = windows.get(address);
        if (window == null) {
            if (windows.size() >= 10_000) return false;
            windows.put(address, new Window(now, 1));
            return true;
        }
        if (window.attempts() >= allowance) return false;
        windows.put(address, new Window(window.start(), window.attempts() + 1));
        return true;
    }
}
