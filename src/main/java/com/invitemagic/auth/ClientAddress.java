package com.invitemagic.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Only rate-limit identities can be derived from the private ingress header. */
@Component
public final class ClientAddress {
    static final String HEADER = "X-InviteMagic-Client-IP";
    private static final Pattern IPV4 = Pattern.compile("(?:0|[1-9][0-9]{0,2})(?:\\.(?:0|[1-9][0-9]{0,2})){3}");
    private static final Pattern IPV6 = Pattern.compile("[0-9A-Fa-f:.]{2,45}");
    private final Set<InetAddress> trustedPeers;

    public ClientAddress(@Value("${app.security.trusted-proxy-addresses:}") String peers,
            @Value("${server.forward-headers-strategy:none}") String forwardingStrategy) {
        if (!"none".equalsIgnoreCase(forwardingStrategy)) {
            throw new IllegalArgumentException("server.forward-headers-strategy must be none");
        }
        if (peers.isBlank()) {
            trustedPeers = Set.of();
            return;
        }
        var entries = peers.split(",", -1);
        if (entries.length > 16) throw invalidPeers();
        var validated = new HashSet<InetAddress>();
        for (String entry : entries) {
            var peer = literal(entry.strip());
            if (peer == null || peer.isAnyLocalAddress() || peer.isMulticastAddress() || !validated.add(peer)) {
                throw invalidPeers();
            }
        }
        trustedPeers = Set.copyOf(validated);
    }

    public String forRateLimit(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        // The container determines this value from the socket in direct mode.
        if (trustedPeers.isEmpty()) return remote == null || remote.isBlank() ? "unknown" : remote;
        var peer = literal(remote);
        if (peer == null) return "unknown";
        if (trustedPeers.contains(peer)) {
            var values = request.getHeaders(HEADER);
            if (values != null && values.hasMoreElements()) {
                var forwarded = literal(values.nextElement());
                if (forwarded != null && !forwarded.isAnyLocalAddress() && !forwarded.isMulticastAddress()
                        && !values.hasMoreElements()) {
                    return forwarded.getHostAddress();
                }
            }
        }
        return peer.getHostAddress();
    }

    private static InetAddress literal(String value) {
        if (value == null || value.length() > 45) return null;
        if (value.indexOf(':') >= 0) {
            if (!IPV6.matcher(value).matches()) return null;
            int lastColon = value.lastIndexOf(':');
            if (value.indexOf('.') >= 0 && !IPV4.matcher(value.substring(lastColon + 1)).matches()) return null;
        } else if (!IPV4.matcher(value).matches()) {
            return null;
        }
        try {
            return InetAddress.ofLiteral(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static IllegalArgumentException invalidPeers() {
        return new IllegalArgumentException("Configure at most 16 unique, exact trusted proxy IP literals");
    }
}
