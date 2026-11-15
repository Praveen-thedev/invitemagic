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
        String templateCode

) {}
