package com.invitemagic.sharing;

import java.time.*;

public final class ShareDtos {
    private ShareDtos() {}
    public record CreateRequest(Instant expiresAt) {}
    public record Created(Long id, String shareUrl, String token, Instant expiresAt) {
        @Override public String toString() { return "Created[redacted]"; }
    }
    public record Metadata(Long id, Instant createdAt, Instant expiresAt, Instant revokedAt) {}
    public record Guest(String brideName, String groomName, LocalDate weddingDate, String venue, String city,
                        String imageUrl, String pdfUrl) {}
}
