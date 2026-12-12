package com.invitemagic.billing;

import com.invitemagic.studio.StudioCheckout;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static com.invitemagic.billing.BillingService.problem;

@RestController
@RequestMapping("/api/v1")
class BillingController {
    record DraftOrder(BillingService.Receipt order) {}
    private final BillingService billing;
    private final BillingRecovery recovery;
    private final StudioCheckout studio;
    private final ProjectAccess access;
    private final JsonMapper json=JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
            DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).build();

    BillingController(BillingService billing,BillingRecovery recovery,StudioCheckout studio,ProjectAccess access) {
        this.billing=billing;
        this.recovery=recovery;
        this.studio=studio;
        this.access=access;
    }

    @GetMapping("/packages")
    BillingService.Catalog packages() { return billing.packages(); }

    @GetMapping("/orders")
    BillingService.History history(@RequestParam(defaultValue="0") int page) { return billing.history(page); }

    @GetMapping("/orders/{id}")
    BillingService.Detail detail(@PathVariable UUID id) { return billing.detail(id); }

    @GetMapping("/studio/drafts/{id}/entitlements")
    ProjectAccess.Access entitlements(@PathVariable UUID id) { return access.draft(id); }

    @GetMapping("/studio/drafts/{id}/order")
    DraftOrder draftOrder(@PathVariable UUID id) { return new DraftOrder(billing.draftOrder(id)); }

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    org.springframework.http.ResponseEntity<org.springframework.http.ProblemDetail> paymentError(
            org.springframework.web.server.ResponseStatusException failure) {
        return org.springframework.http.ResponseEntity.status(failure.getStatusCode()).body(
                org.springframework.http.ProblemDetail.forStatusAndDetail(failure.getStatusCode(),
                        com.invitemagic.auth.CustomerMessages.detail(failure.getReason())));
    }

    @PostMapping(path="/orders",consumes=MediaType.APPLICATION_JSON_VALUE)
    BillingService.Receipt start(@RequestHeader("Idempotency-Key") UUID key,HttpServletRequest request) throws IOException {
        var body=command(request,5);
        String draft=text(body,"draft"),code=text(body,"packageCode"),hash=text(body,"fingerprint");
        var version=body.path("packageVersion");
        var revision=body.path("revision");
        if(!code.matches("[A-Z]{1,16}") || !hash.matches("[a-f0-9]{64}") || !version.isIntegralNumber()
                || !version.canConvertToInt() || version.asInt()<1 || !revision.isIntegralNumber()
                || !revision.canConvertToLong() || revision.asLong()<0 || !draft.matches("[0-9a-f-]{36}")) throw invalid();
        UUID project;
        try { project=UUID.fromString(draft); } catch(IllegalArgumentException e) { throw invalid(); }
        return studio.start(project,key,code,version.asInt(),revision.asLong(),hash);
    }

    @PostMapping(path="/orders/{id}/verify",consumes=MediaType.APPLICATION_JSON_VALUE)
    BillingService.Receipt verify(@PathVariable UUID id,HttpServletRequest request) throws IOException {
        var body=command(request,2);
        String payment=text(body,"paymentId"),signature=text(body,"signature");
        if(!payment.matches("pay_[A-Za-z0-9]{1,52}") || !signature.matches("[0-9a-fA-F]{64}")) throw invalid();
        return billing.verify(id,payment,signature);
    }

    @PostMapping(path="/webhooks/razorpay",consumes=MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void webhook(@RequestHeader(value="X-Razorpay-Event-Id",required=false) String id,
            @RequestHeader(value="X-Razorpay-Signature",required=false) String signature,
            HttpServletRequest request) throws IOException {
        recovery.receive(id,signature,read(request,64*1024));
    }

    private JsonNode command(HttpServletRequest request,int fields) throws IOException {
        try {
            var body=json.readTree(read(request,2048));
            if(body==null || !body.isObject() || body.size()!=fields) throw invalid();
            return body;
        } catch(JacksonException e) { throw invalid(); }
    }

    private static String text(JsonNode node,String field) {
        var value=node.path(field);
        if(!value.isString()) throw invalid();
        return value.asString();
    }

    private static byte[] read(HttpServletRequest request,int limit) throws IOException {
        if(request.getContentLengthLong()>limit) throw problem(HttpStatus.PAYLOAD_TOO_LARGE,"Payment document is too large");
        byte[] body=request.getInputStream().readNBytes(limit+1);
        if(body.length>limit) throw problem(HttpStatus.PAYLOAD_TOO_LARGE,"Payment document is too large");
        return body;
    }

    private static org.springframework.web.server.ResponseStatusException invalid() {
        return problem(HttpStatus.BAD_REQUEST,"Payment request is invalid");
    }
}

