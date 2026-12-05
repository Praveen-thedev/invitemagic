package com.invitemagic.auth;

import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> status(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).headers(exception.getHeaders()).body(
                ProblemDetail.forStatusAndDetail(exception.getStatusCode(), CustomerMessages.detail(exception.getReason())));
    }
    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ProblemDetail> unauthenticated(AuthenticationException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).header("WWW-Authenticate", "Bearer")
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, CustomerMessages.detail("Authentication required")));
    }
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ProblemDetail> forbidden(AccessDeniedException exception) {
        return problem(HttpStatus.FORBIDDEN, "Access denied");
    }
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> invalid(Exception exception) {
        if (exception instanceof MethodArgumentNotValidException invalid
                && invalid.getBindingResult().hasFieldErrors("language")) {
            return problem(HttpStatus.BAD_REQUEST, "Unsupported invitation language");
        }
        return problem(HttpStatus.BAD_REQUEST, "Invalid request");
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ProblemDetail> conflict(DataIntegrityViolationException exception) {
        log.warn("event=data_conflict");
        return problem(HttpStatus.CONFLICT, "Unable to complete request with these details");
    }
    @ExceptionHandler({org.springframework.dao.PessimisticLockingFailureException.class,org.springframework.dao.OptimisticLockingFailureException.class})
    ResponseEntity<ProblemDetail> concurrentWrite(Exception exception) {
        return problem(HttpStatus.CONFLICT, "Concurrent update; retry with the same submission key");
    }
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    void disconnected(HttpServletResponse response) {
        // A cancelled binary response cannot carry a Problem Detail.
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception exception) {
        if (exception instanceof org.springframework.web.ErrorResponse error) {
            return ResponseEntity.status(error.getStatusCode()).body(
                    ProblemDetail.forStatusAndDetail(error.getStatusCode(), CustomerMessages.detail("Request could not be completed")));
        }
        // Do not log request DTOs, tokens, credentials, SQL bind values, or server paths.
        log.error("event=request_failed exceptionType={}", exception.getClass().getSimpleName());
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Request could not be completed");
    }
    private ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
        return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, CustomerMessages.detail(detail)));
    }
}
