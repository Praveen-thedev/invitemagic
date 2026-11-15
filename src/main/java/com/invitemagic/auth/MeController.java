package com.invitemagic.auth;

import com.invitemagic.auth.dto.ProfileResponse;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.invitemagic.invitation.InvitationService;
import com.invitemagic.invitation.InvitationController;
import com.invitemagic.invitation.dto.InvitationDetailResponse;
import org.springframework.data.domain.Page;
import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api/v1/me")
public class MeController {
    private final CurrentCustomer current;
    private final UserAccountRepository users;
    private final InvitationService invitations;
    public MeController(CurrentCustomer current, UserAccountRepository users, InvitationService invitations) {
        this.current = current;
        this.users = users;
        this.invitations = invitations;
    }
    @GetMapping @Transactional(readOnly = true)
    public ProfileResponse me() {
        UserAccount account = users.findById(current.principal().userId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required"));
        return new ProfileResponse(account.getId(), account.getCustomer().getCustomerName(), account.getRole().name());
    }

    @GetMapping("/invitations")
    public Page<InvitationDetailResponse> invitations(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size, HttpServletRequest request) {
        return invitations.getInvitations(InvitationController.pagination(page, size, request));
    }
}
