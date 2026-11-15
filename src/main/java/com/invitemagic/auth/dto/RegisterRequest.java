package com.invitemagic.auth.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;

public record RegisterRequest(
        @NotBlank @Email @Size(max = 190) @Pattern(regexp = "[\\x21-\\x7E]+") String login,
        @NotBlank @Pattern(regexp = "[\\x20-\\x7E]{12,64}") String password,
        @NotBlank @Size(max = 150) String displayName,
        @NotBlank @Pattern(regexp = "^\\+?[0-9]{10,15}$") String phoneNumber
) {
    @Override public String toString() { return "RegisterRequest[redacted]"; }
    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported registration field");
    }
}
