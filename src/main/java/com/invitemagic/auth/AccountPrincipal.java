package com.invitemagic.auth;

import java.security.Principal;

public record AccountPrincipal(Long userId, Long customerId) implements Principal {
    @Override public String getName() { return userId.toString(); }
}
