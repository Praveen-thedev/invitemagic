package com.invitemagic.sharing;
import org.springframework.web.bind.annotation.*;
import org.springframework.core.io.*;
import org.springframework.http.*;
import com.invitemagic.storage.AuthorizedAssetDownloads;

@RestController
@RequestMapping("/api/v1/public/invitations/{token}")
public class PublicInvitationController {
    private final InvitationShareService service;
    private final AuthorizedAssetDownloads downloads;
    public PublicInvitationController(InvitationShareService service,AuthorizedAssetDownloads downloads) { this.service=service;this.downloads=downloads; }
    @GetMapping public ShareDtos.Guest guest(@PathVariable String token) { return service.guest(token); }
    @GetMapping("/image") public ResponseEntity<Resource> image(@PathVariable String token) { return file(token,false); }
    @GetMapping("/pdf") public ResponseEntity<Resource> pdf(@PathVariable String token) { return file(token,true); }
    private ResponseEntity<Resource> file(String token,boolean pdf) {
        var download=downloads.sharedFile(token,false,pdf);
        return ResponseEntity.ok().contentLength(download.length()).contentType(pdf?MediaType.APPLICATION_PDF:MediaType.IMAGE_PNG)
                .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.inline().filename(pdf?"invitation.pdf":"invitation.png").build().toString())
                .body(download.resource());
    }
}
