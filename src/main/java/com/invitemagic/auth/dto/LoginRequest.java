package com.invitemagic.auth.dto;

import jakarta.validation.constraints.*;

public record LoginRequest(
        @NotBlank @Email @Size(max = 190) @Pattern(regexp = "[\\x21-\\x7E]+") String login,
        @NotBlank @Pattern(regexp = "[\\x20-\\x7E]{1,64}") String password
) {
    @Override public String toString() { return "LoginRequest[redacted]"; }
}
