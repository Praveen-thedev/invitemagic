package com.invitemagic.invitation;

import com.invitemagic.invitation.dto.*;
import jakarta.validation.Valid;
import org.springframework.core.io.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Pageable;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Set;

import java.nio.file.Files;
import java.nio.file.Path;

@RestController
@RequestMapping("/api/v1/invitations")
public class InvitationController {

    private final InvitationService invitationService;

    public InvitationController(InvitationService invitationService) {
        this.invitationService = invitationService;
    }

    @PostMapping
    public ResponseEntity<InvitationResponse> create(
            @Valid @RequestBody CreateInvitationRequest request,
            @RequestHeader(value="Idempotency-Key",required=false) String key)
            throws Exception {

        InvitationResponse response =
                key==null ? invitationService.createInvitation(request) : invitationService.createInvitation(request,key);

        var result=ResponseEntity.status("GENERATED".equals(response.status())?HttpStatus.CREATED:HttpStatus.ACCEPTED)
                .header(HttpHeaders.LOCATION,"/api/v1/invitations/"+response.invitationId());
        if (!"GENERATED".equals(response.status())) result.header(HttpHeaders.RETRY_AFTER,"5");
        return result.body(response);
    }

    @GetMapping
    public Page<InvitationDetailResponse> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            HttpServletRequest request) {
        return invitationService.getInvitations(pagination(page, size, request));
    }

    public static Pageable pagination(int page, int size, HttpServletRequest request) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "page must be nonnegative and size must be between 1 and 100");
        }
        if ((long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Requested page offset exceeds the supported range");
        }
        String[] sorts = request.getParameterValues("sort");
        var orders = new ArrayList<Sort.Order>();
        if (sorts == null) {
            orders.add(Sort.Order.desc("id"));
        } else {
            for (String sort : sorts) {
                String[] parts = sort.split(",", -1);
                if (parts.length < 1 || parts.length > 2
                        || !Set.of("id", "createdAt", "status").contains(parts[0])
                        || (parts.length == 2 && !parts[1].equalsIgnoreCase("asc")
                        && !parts[1].equalsIgnoreCase("desc"))) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "sort must use id, createdAt, or status and optional asc or desc");
                }
                orders.add(new Sort.Order(parts.length == 1 ? Sort.Direction.ASC
                        : Sort.Direction.fromString(parts[1]), parts[0]));
            }
            if (orders.stream().noneMatch(order -> order.getProperty().equals("id"))) {
                orders.add(Sort.Order.desc("id"));
            }
        }
        return PageRequest.of(page, size, Sort.by(orders));
    }

    @GetMapping("/{id}")
    public InvitationDetailResponse getInvitation(@PathVariable Long id) {
        return invitationService.getInvitation(id);
    }

    @GetMapping("/{id}/image")
    public ResponseEntity<Resource> getImage(@PathVariable Long id)
            throws Exception {

        return getFile(id, "image");
    }

    @GetMapping("/{id}/pdf")
    public ResponseEntity<Resource> getPdf(@PathVariable Long id)
            throws Exception {

        return getFile(id, "pdf");
    }

    private ResponseEntity<Resource> getFile(
            Long id, String type) throws Exception {

        Path path = invitationService.getFile(id, type);

        if (!Files.exists(path)) {
            return ResponseEntity.notFound().build();
        }

        Resource resource = new FileSystemResource(path);

        MediaType mediaType = type.equals("image")
                ? MediaType.IMAGE_PNG
                : MediaType.APPLICATION_PDF;

        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline()
                                .filename(path.getFileName().toString())
                                .build()
                                .toString()
                )
                .body(resource);
    }
}
