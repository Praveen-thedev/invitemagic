package com.invitemagic.rsvp;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import com.invitemagic.invitation.InvitationController;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.data.domain.*;

@RestController
public class RsvpController {
    private final RsvpService service;
    public RsvpController(RsvpService service) { this.service=service; }
    @PostMapping("/api/v1/public/shares/{token}/rsvps") @ResponseStatus(HttpStatus.CREATED)
    public RsvpDtos.Acknowledgement submit(@PathVariable String token,@RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody RsvpDtos.Submit request) { return service.submit(token,key,request); }
    @GetMapping("/api/v1/invitations/{id}/rsvps")
    public Page<RsvpDtos.Owner> list(@PathVariable Long id,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,HttpServletRequest request) {
        // Reuse strict pagination validation; RSVP order is deliberately fixed and deterministic.
        var checked=InvitationController.pagination(page,size,request);
        String sort=request.getParameter("sort");
        if(sort!=null && !sort.equals("createdAt,desc") && !sort.equals("id,desc"))
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported RSVP sort");
        return service.list(id,PageRequest.of(checked.getPageNumber(),checked.getPageSize(),Sort.by(Sort.Order.desc("createdAt"),Sort.Order.desc("id"))));
    }
    @GetMapping("/api/v1/invitations/{id}/rsvps/summary") public RsvpDtos.Summary summary(@PathVariable Long id) { return service.summary(id); }
    @PatchMapping("/api/v1/invitations/{id}/rsvp-settings")
    public RsvpDtos.Settings configure(@PathVariable Long id,@Valid @RequestBody RsvpDtos.Settings request) { return service.configure(id,request); }
}
