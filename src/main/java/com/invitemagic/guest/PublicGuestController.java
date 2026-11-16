package com.invitemagic.guest;

import com.invitemagic.rsvp.*;
import com.invitemagic.sharing.InvitationShareService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.core.io.*;
import com.invitemagic.storage.AuthorizedAssetDownloads;

@RestController @RequestMapping("/api/v1/public/guests/{token}")
public class PublicGuestController {
    private final GuestService guests; private final RsvpService rsvps; private final InvitationShareService shares;
    private final AuthorizedAssetDownloads downloads;
    public PublicGuestController(GuestService guests,RsvpService rsvps,InvitationShareService shares,AuthorizedAssetDownloads downloads){this.guests=guests;this.rsvps=rsvps;this.shares=shares;this.downloads=downloads;}
    @GetMapping("/invitation") public GuestDtos.PublicView view(@PathVariable String token){return guests.publicView(token);}
    @PostMapping("/rsvp") public RsvpDtos.Acknowledgement reply(@PathVariable String token,@Valid @RequestBody GuestDtos.Reply request){return rsvps.submitGuest(token,request);}
    @GetMapping("/image") public ResponseEntity<Resource> image(@PathVariable String token){return file(token,false);}
    @GetMapping("/pdf") public ResponseEntity<Resource> pdf(@PathVariable String token){return file(token,true);}
    private ResponseEntity<Resource> file(String token,boolean pdf){var download=downloads.sharedFile(token,true,pdf);return ResponseEntity.ok().contentLength(download.length()).contentType(pdf?MediaType.APPLICATION_PDF:MediaType.IMAGE_PNG)
            .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.inline().filename(pdf?"invitation.pdf":"invitation.png").build().toString())
            .body(download.resource());}
}
