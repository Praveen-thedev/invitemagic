package com.invitemagic.rsvp;
import jakarta.validation.constraints.*;
import java.time.Instant;

public final class RsvpDtos {
    private RsvpDtos() {}
    public record Submit(@NotBlank @Size(max=150) String guestName,@NotNull RsvpResponse response,
                         @NotNull @Min(0) @Max(20) Integer attendeeCount,@Size(max=1000) String message) {
        @Override public String toString() { return "Submit[redacted]"; }
    }
    public record Settings(@NotNull Boolean enabled,Instant deadline,@NotNull @Min(1) @Max(20) Integer maxPartySize) {}
    public record Acknowledgement(Long id) {}
    public record Owner(Long id,String guestName,RsvpResponse response,int attendeeCount,String message,Instant createdAt,Instant updatedAt) {}
    public record Summary(Long invitationId,long totalResponses,long attendingResponses,long declinedResponses,long maybeResponses,long confirmedAttendees) {}
}
