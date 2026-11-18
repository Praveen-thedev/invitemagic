package com.invitemagic.invitation;

import com.invitemagic.invitation.dto.InvitationDetailResponse;
import com.invitemagic.auth.CustomerMessages;
import com.invitemagic.invitation.dto.UpdateInvitationRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/invitations")
public class InvitationEditingController {
    private final InvitationEditingService service;

    public InvitationEditingController(InvitationEditingService service) {
        this.service = service;
    }

    @PatchMapping("/{id}")
    public InvitationDetailResponse update(@PathVariable Long id,
                                           @Valid @RequestBody UpdateInvitationRequest request) {
        return service.update(id, request);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleFailure(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).body(
                ProblemDetail.forStatusAndDetail(exception.getStatusCode(), CustomerMessages.detail(exception.getReason())));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class})
    public ResponseEntity<ProblemDetail> handleInvalidInput(Exception exception) {
        return ResponseEntity.badRequest().body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                CustomerMessages.detail("Provide supported non-null fields with nonblank values, valid lengths, and a weddingDate in yyyy-MM-dd format on or after today")));
    }
}
