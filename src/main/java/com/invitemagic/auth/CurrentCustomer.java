package com.invitemagic.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Component
public class CurrentCustomer {
    private static final Logger log = LoggerFactory.getLogger(CurrentCustomer.class);

    public AccountPrincipal principal() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AccountPrincipal principal)) {
            throw new AuthenticationCredentialsNotFoundException("Authentication required");
        }
        if (authentication.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals("ROLE_CUSTOMER"))) {
            throw new AccessDeniedException("Customer access required");
        }
        return principal;
    }

    public Long customerId() { return principal().customerId(); }

    public ResponseStatusException notFound(Long invitationId) {
        log.warn("event=invitation_access_not_found userId={} invitationId={}", principal().userId(), invitationId);
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Invitation not found");
    }
}
