package com.invitemagic.sharing;
import org.springframework.web.bind.annotation.*;
import org.springframework.core.io.*;
import org.springframework.http.*;
import java.nio.file.Path;

@RestController
@RequestMapping("/api/v1/public/invitations/{token}")
public class PublicInvitationController {
    private final InvitationShareService service;
    public PublicInvitationController(InvitationShareService service) { this.service=service; }
    @GetMapping public ShareDtos.Guest guest(@PathVariable String token) { return service.guest(token); }
    @GetMapping("/image") public ResponseEntity<Resource> image(@PathVariable String token) { return file(token,false); }
    @GetMapping("/pdf") public ResponseEntity<Resource> pdf(@PathVariable String token) { return file(token,true); }
    private ResponseEntity<Resource> file(String token,boolean pdf) {
        Path path=service.file(token,pdf);
        return ResponseEntity.ok().contentType(pdf?MediaType.APPLICATION_PDF:MediaType.IMAGE_PNG)
                .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.inline().filename(pdf?"invitation.pdf":"invitation.png").build().toString())
                .body(new FileSystemResource(path));
    }
}
