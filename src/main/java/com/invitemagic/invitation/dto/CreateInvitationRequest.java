package com.invitemagic.invitation.dto;

import jakarta.validation.constraints.*;
import java.time.LocalDate;

public record CreateInvitationRequest(

        @Pattern(regexp = "^\\+?[0-9]{10,15}$")
        String phoneNumber,

        @Size(max = 150)
        String customerName,

        @NotBlank
        @Size(max = 150)
        String brideName,

        @NotBlank
        @Size(max = 150)
        String groomName,

        @NotNull
        @FutureOrPresent
        LocalDate weddingDate,

        @NotBlank
        @Size(max = 300)
        String venue,

        @Size(max = 100)
        String city,

        @NotBlank
        String templateCode,

        @Pattern(regexp = "en|hi")
        String language

) {
    public CreateInvitationRequest {
        if (language == null) language = "en";
    }

    public CreateInvitationRequest(String phoneNumber, String customerName, String brideName,
            String groomName, LocalDate weddingDate, String venue, String city, String templateCode) {
        this(phoneNumber, customerName, brideName, groomName, weddingDate, venue, city, templateCode, "en");
    }
}
