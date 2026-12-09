package com.invitemagic.billing;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/v1")
class BillingController {
    private final BillingService billing;
    private final ProjectEntitlements entitlements;
    private final JsonMapper json;

    BillingController(BillingService billing, ProjectEntitlements entitlements, JsonMapper json) {
        this.billing = billing;
        this.entitlements = entitlements;
        this.json = json;
    }

    @GetMapping("/packages")
    Map<String, Object> packages(Locale locale) { return billing.packages(locale); }

    record ProjectView(ProjectEntitlements.Access access, BillingService.View order) {}

    @GetMapping("/studio/drafts/{id}/entitlements")
    ProjectView entitlements(@PathVariable UUID id) {
        return new ProjectView(entitlements.access(id), billing.project(id));
    }

    @PostMapping(path = "/orders", consumes = MediaType.APPLICATION_JSON_VALUE)
    BillingService.View create(HttpServletRequest request, @RequestHeader("Idempotency-Key") UUID key) throws IOException {
        var body = read(request);
        if (body.size() != 4 || !body.path("revision").canConvertToLong() || !body.path("revision").isIntegralNumber()
                || !body.path("version").canConvertToInt() || !body.path("version").isIntegralNumber()) throw BillingService.badRequest();
        try {
            return billing.create(UUID.fromString(body.path("project").asText()), body.path("revision").asLong(),
                    body.path("packageCode").asText(), body.path("version").asInt(), key);
        } catch (IllegalArgumentException invalid) { throw BillingService.badRequest(); }
    }

    @GetMapping("/orders")
    BillingService.History history(@RequestParam(defaultValue = "0") int page) { return billing.history(page); }

    @GetMapping("/orders/{id}")
    BillingService.View get(@PathVariable UUID id) { return billing.get(id); }

    @PostMapping(path = "/orders/{id}/verify", consumes = MediaType.APPLICATION_JSON_VALUE)
    BillingService.View verify(@PathVariable UUID id, HttpServletRequest request) throws IOException {
        var body = read(request);
        if (body.size() != 3) throw BillingService.badRequest();
        return billing.verify(id, body.path("razorpay_order_id").asText(),
                body.path("razorpay_payment_id").asText(), body.path("razorpay_signature").asText());
    }

    @PostMapping(path = "/webhooks/razorpay", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void webhook(HttpServletRequest request,
                 @RequestHeader("X-Razorpay-Event-Id") String eventId,
                 @RequestHeader("X-Razorpay-Signature") String signature) throws IOException {
        billing.receive(eventId, signature, bytes(request, 65536));
    }

    private JsonNode read(HttpServletRequest request) throws IOException {
        try {
            var body = json.readTree(bytes(request, 2048));
            if (body == null || !body.isObject()) throw BillingService.badRequest();
            return body;
        } catch (tools.jackson.core.JacksonException invalid) { throw BillingService.badRequest(); }
    }

    private static byte[] bytes(HttpServletRequest request, int limit) throws IOException {
        byte[] bytes = request.getInputStream().readNBytes(limit + 1);
        if (bytes.length > limit) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Payment request too large");
        return bytes;
    }
}
