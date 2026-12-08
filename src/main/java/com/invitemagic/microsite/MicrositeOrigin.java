package com.invitemagic.microsite;

import java.net.URI;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
final class MicrositeOrigin {
    private final URI origin;

    MicrositeOrigin(@Value("${app.microsite.public-origin:}") String value) {
        origin = value.isBlank() ? null : URI.create(value);
        if (origin == null) return;
        boolean https = "https".equals(origin.getScheme());
        boolean local = "http".equals(origin.getScheme()) && origin.getHost() != null
                && Set.of("localhost", "127.0.0.1", "[::1]").contains(origin.getHost());
        if ((!https && !local) || origin.getHost() == null || origin.getRawUserInfo() != null
                || origin.getRawQuery() != null || origin.getRawFragment() != null
                || !Set.of("", "/").contains(origin.getRawPath())) {
            throw new IllegalStateException("Wedding website public origin must be HTTPS or loopback HTTP");
        }
    }

    String link(String slug) { return origin == null ? null : origin.resolve("/w/" + slug).toASCIIString(); }
}
