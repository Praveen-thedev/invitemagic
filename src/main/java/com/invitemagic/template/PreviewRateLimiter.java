package com.invitemagic.template;

import jakarta.servlet.http.HttpServletRequest;
import com.invitemagic.auth.CustomerMessages;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;
import java.util.LinkedHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** Separate node-local budget; never consumes authentication/RSVP limiter state. */
public class PreviewRateLimiter implements HandlerInterceptor {
    private record Window(long started, int count) {}
    private final LinkedHashMap<String, Window> clients = new LinkedHashMap<>();
    private final PreviewProperties limits;
    private final LongSupplier nanos;
    public PreviewRateLimiter(PreviewProperties limits) { this(limits, System::nanoTime); }
    PreviewRateLimiter(PreviewProperties limits, LongSupplier nanos) { this.limits = limits; this.nanos = nanos; }

    @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws java.io.IOException {
        if (!request.getMethod().equals("GET") && !request.getMethod().equals("HEAD")) return true;
        response.setHeader("Cache-Control", "no-store");
        // Never parse client-supplied Forwarded or X-Forwarded-For headers.
        if (allow(request.getRemoteAddr())) return true;
        response.setStatus(429);
        response.setHeader("Retry-After", Long.toString(limits.rateWindowSeconds()));
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/problem+json");
        var locale = CustomerMessages.locale(request);
        if (locale.getLanguage().equals("hi")) response.setCharacterEncoding("UTF-8");
        String detail = CustomerMessages.detail("Too many preview requests; retry later", locale);
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Too Many Requests\",\"status\":429,\"detail\":\"" + detail + "\"}");
        return false;
    }

    private synchronized boolean allow(String address) {
        long now = nanos.getAsLong();
        long window = TimeUnit.SECONDS.toNanos(limits.rateWindowSeconds());
        var iterator = clients.values().iterator();
        while (iterator.hasNext()) {
            if (now - iterator.next().started() < window) break;
            iterator.remove();
        }
        Window previous = clients.get(address);
        if (previous == null) {
            if (clients.size() >= limits.rateMaxClients()) return false;
            clients.put(address, new Window(now, 1));
            return true;
        }
        if (previous.count() >= limits.requestsPerWindow()) return false;
        clients.put(address, new Window(previous.started(), previous.count() + 1));
        return true;
    }
}
