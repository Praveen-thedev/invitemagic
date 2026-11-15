package com.invitemagic.sharing;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import java.util.List;
import static com.invitemagic.sharing.ShareDtos.*;

@RestController
@RequestMapping("/api/v1/invitations/{invitationId}/share-links")
public class InvitationShareController {
    private final InvitationShareService service;
    public InvitationShareController(InvitationShareService service) { this.service=service; }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public Created create(@PathVariable Long invitationId,@RequestBody(required=false) CreateRequest request) { return service.create(invitationId,request); }
    @GetMapping public List<Metadata> list(@PathVariable Long invitationId) { return service.list(invitationId); }
    @DeleteMapping("/{shareLinkId}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable Long invitationId,@PathVariable Long shareLinkId) { service.revoke(invitationId,shareLinkId); }
}
