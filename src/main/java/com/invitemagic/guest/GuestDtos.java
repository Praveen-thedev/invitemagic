package com.invitemagic.guest;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import com.invitemagic.rsvp.RsvpResponse;
import com.invitemagic.sharing.ShareDtos;
import java.time.Instant;

public final class GuestDtos {
    private GuestDtos() {}
    public record Create(@NotBlank @Size(max=150) String guestName,@Email @Size(max=190) String email,
            @Pattern(regexp="^$|^\\+[1-9][0-9]{7,14}$") String phoneNumber,@Size(max=150) String householdName,
            @Min(1) @Max(20) Integer invitedSeats) {
        @Override public String toString(){return "Create[redacted]";}
    }
    public record Patch(@Size(max=150) @Pattern(regexp="(?s).*\\S.*") String guestName,
            @Email @Size(max=190) String email,@Pattern(regexp="^$|^\\+[1-9][0-9]{7,14}$") String phoneNumber,
            @Size(max=150) String householdName,@Min(1) @Max(20) Integer invitedSeats,@NotNull Long version) {
        @JsonAnySetter public void reject(String name,Object value){throw new IllegalArgumentException("Unsupported guest field");}
        @Override public String toString(){return "Patch[redacted]";}
    }
    public record View(Long id,String guestName,String email,String phoneNumber,String householdName,int invitedSeats,
            String status,int attendingCount,Instant createdAt,Instant updatedAt,long version) {}
    public record Summary(long totalGuests,long pendingGuests,long acceptedGuests,long declinedGuests,long maybeGuests,long invitedSeats,long confirmedAttendees) {}
    public record PublicView(String salutation,int invitedSeats,ShareDtos.Guest invitation) {}
    public record Reply(@NotNull RsvpResponse response,@NotNull @Min(0) @Max(20) Integer attendeeCount) {
        @JsonAnySetter public void reject(String name,Object value){throw new IllegalArgumentException("Unsupported RSVP field");}
    }
    public record ImportResult(int imported) {}
}
