package com.invitemagic.guest;

import com.invitemagic.invitation.InvitationController;
import com.invitemagic.sharing.*;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.data.domain.*;
import org.springframework.web.multipart.MultipartFile;

@RestController @RequestMapping("/api/v1/invitations/{invitationId}/guests")
public class GuestController {
    private final GuestService service; private final InvitationShareService shares;
    public GuestController(GuestService service,InvitationShareService shares){this.service=service;this.shares=shares;}
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public GuestDtos.View create(@PathVariable Long invitationId,@Valid @RequestBody GuestDtos.Create request){return service.create(invitationId,request);}
    @GetMapping public Page<GuestDtos.View> list(@PathVariable Long invitationId,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="ALL") String status,HttpServletRequest request) {
        var validated=InvitationController.pagination(page,size,request);
        String[] sorts=request.getParameterValues("sort");
        if(sorts!=null) for(String sort:sorts) if(!sort.matches("(id|createdAt),(asc|desc)"))
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported guest sort");
        return service.list(invitationId,search,status,validated);
    }
    @GetMapping("/{guestId}") public GuestDtos.View detail(@PathVariable Long invitationId,@PathVariable Long guestId){return service.detail(invitationId,guestId);}
    @PatchMapping("/{guestId}") public GuestDtos.View patch(@PathVariable Long invitationId,@PathVariable Long guestId,@Valid @RequestBody GuestDtos.Patch request){return service.patch(invitationId,guestId,request);}
    @DeleteMapping("/{guestId}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@PathVariable Long invitationId,@PathVariable Long guestId){service.delete(invitationId,guestId);}
    @GetMapping("/summary") public GuestDtos.Summary summary(@PathVariable Long invitationId){return service.summary(invitationId);}
    @PostMapping(value="/import",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) public GuestDtos.ImportResult upload(@PathVariable Long invitationId,@RequestPart("file") MultipartFile file){return service.importCsv(invitationId,file);}
    @GetMapping("/export") public ResponseEntity<byte[]> export(@PathVariable Long invitationId){return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
            .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename("invitation-guests.csv").build().toString())
            .body(service.exportCsv(invitationId));}
    @PostMapping("/{guestId}/share-links") @ResponseStatus(HttpStatus.CREATED)
    public ShareDtos.Created share(@PathVariable Long invitationId,@PathVariable Long guestId,@RequestBody(required=false) ShareDtos.CreateRequest request){return shares.createGuest(invitationId,guestId,request);}
    @PostMapping("/{guestId}/share-links/{linkId}/revoke") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable Long invitationId,@PathVariable Long guestId,@PathVariable Long linkId){shares.revokeGuest(invitationId,guestId,linkId);}
}
