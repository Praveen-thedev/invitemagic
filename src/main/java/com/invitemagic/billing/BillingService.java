package com.invitemagic.billing;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.studio.StudioPurchaseEligibility;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import org.springframework.context.MessageSource;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
class BillingService {
    private static final Set<String> EVENTS = Set.of("payment.authorized", "payment.captured",
            "payment.failed", "order.paid", "refund.processed");
    record Checkout(String key, String providerOrder) {}
    record View(String id, String project, String packageCode, int version, long amount,
                String currency, int hostingDays, String status, Checkout checkout,
                Instant createdAt, Instant paidAt, Long invitationId, String fulfillment, boolean needsReview) {}
    record History(List<View> orders, boolean hasMore) {}

    private final BillingSettings settings;
    private final BillingLedger ledger;
    private final StudioPurchaseEligibility studio;
    private final CurrentCustomer current;
    private final ObjectProvider<PaymentGateway> gateways;
    private final JsonMapper json;
    private final MeterRegistry meters;
    private final MessageSource messages;
    record Offer(String code, int version, long amount, String currency, List<BillingSettings.Feature> features,
                 int hostingDays, String name, String description) {}

    BillingService(BillingSettings settings, BillingLedger ledger, StudioPurchaseEligibility studio,
                   CurrentCustomer current, ObjectProvider<PaymentGateway> gateways, JsonMapper json, MeterRegistry meters,
                   MessageSource messages) {
        this.settings = settings;
        this.ledger = ledger;
        this.studio = studio;
        this.current = current;
        this.gateways = gateways;
        this.json = json;
        this.meters = meters;
        this.messages = messages;
    }

    Map<String, Object> packages(Locale locale) {
        var offers = settings.packages().stream().map(p -> new Offer(p.code(), p.version(), p.amount(), p.currency(),
                p.features(), p.hostingDays(), messages.getMessage("billing." + p.code() + ".name", null, locale),
                messages.getMessage("billing." + p.code() + ".description", null, locale))).toList();
        return Map.of("checkoutEnabled", settings.checkoutEnabled(), "packages", offers,
                "videoAvailable", studio.videoAvailable());
    }

    View create(UUID project, long revision, String code, int version, UUID key) {
        long owner = current.customerId();
        if (settings.available()) {
            var replay = ledger.replay(owner, key, project, code, version);
            if (replay.isPresent()) return view(replay.get());
        }
        if (!settings.checkoutEnabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Checkout is paused");
        var offer = settings.packages().stream().filter(p -> p.code().equals(code) && p.version() == version)
                .findFirst().orElseThrow(() -> BillingLedger.conflict("Package changed; refresh prices"));
        if (!offer.features().containsAll(studio.check(project, revision)))
            throw BillingLedger.conflict("Select a package covering the reviewed draft");
        if (offer.features().contains(BillingSettings.Feature.VIDEO) && !studio.videoAvailable())
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Cinematic video renderer is unavailable");
        var reservation = ledger.reserve(owner, project, key, revision, offer);
        var order = reservation.order();
        if (reservation.create()) {
            try {
                ledger.link(order.id(), gateway().create(order.id(), order.amount(), order.currency()));
                metric("create_linked");
            } catch (PaymentGateway.Unavailable | org.springframework.dao.DuplicateKeyException e) {
                ledger.flag(order.id(), "CREATE_UNCERTAIN");
                metric("create_uncertain");
            }
        }
        return get(UUID.fromString(order.id()));
    }

    View get(UUID id) {
        requireBilling();
        return view(ledger.owned(id.toString(), current.customerId()));
    }

    View project(UUID id) {
        if (!settings.available()) return null;
        return ledger.forDraft(id.toString(), current.customerId()).map(this::view).orElse(null);
    }

    History history(int page) {
        if (page < 0 || page > 1000) throw badRequest();
        if (!settings.available()) return new History(List.of(), false);
        var result = ledger.history(current.customerId(), page);
        return new History(result.stream().limit(20).map(this::view).toList(), result.size() > 20);
    }

    View verify(UUID id, String providerOrder, String payment, String signature) {
        requireBilling();
        long owner = current.customerId();
        var local = ledger.owned(id.toString(), owner);
        if (!validPayment(payment) || local.providerOrder() == null || !local.providerOrder().equals(providerOrder)
                || !PaymentSignatures.matches(signature, settings.keySecret, PaymentSignatures.checkout(local.providerOrder(), payment))) {
            metric("callback_rejected");
            throw badRequest();
        }
        try {
            var evidence = gateway().payment(payment);
            if (!payment.equals(evidence.id()) || !local.providerOrder().equals(evidence.orderId())) throw badRequest();
            ledger.record(local.id(), gateway().order(local.providerOrder()), List.of(evidence));
            metric("callback_checked");
        } catch (PaymentGateway.Unavailable unavailable) {
            ledger.markPending(local.id());
            metric("callback_delayed");
        }
        return view(ledger.owned(id.toString(), owner));
    }

    void receive(String eventId, String signature, byte[] raw) {
        requireBilling();
        boolean valid = PaymentSignatures.matches(signature, settings.webhookSecret, raw);
        valid |= PaymentSignatures.matches(signature, settings.previousWebhookSecret, raw);
        if (!valid) {
            metric("webhook_rejected");
            throw badRequest();
        }
        if (eventId == null || !eventId.matches("[A-Za-z0-9_-]{1,128}")) throw badRequest();
        JsonNode event;
        try { event = json.readTree(raw); }
        catch (tools.jackson.core.JacksonException invalid) { throw badRequest(); }
        String type = event.path("event").asText();
        if (!EVENTS.contains(type)) return;
        var payload = event.path("payload");
        var payment = payload.path("payment").path("entity");
        String paymentId = payment.path("id").asText(payload.path("refund").path("entity").path("payment_id").asText());
        String orderId = payment.path("order_id").asText(payload.path("order").path("entity").path("id").asText());
        if (!validPayment(paymentId) && !validOrder(orderId)) throw badRequest();
        ledger.receive(new BillingLedger.Event(eventId, PaymentSignatures.digest(raw), type,
                validOrder(orderId) ? orderId : null, validPayment(paymentId) ? paymentId : null));
        metric("webhook_received");
    }

    @Scheduled(fixedDelayString = "${app.billing.reconcile-interval-ms:15000}", initialDelayString = "${app.billing.reconcile-initial-ms:15000}")
    void process() {
        if (!settings.available()) return;
        for (int i = 0; i < 4; i++) {
            var event = ledger.claimEvent();
            if (event.isEmpty()) break;
            processEvent(event.get());
        }
        ledger.claimOrder().ifPresent(this::reconcile);
    }

    private void processEvent(BillingLedger.Event event) {
        boolean processed = false;
        try {
            var payment = event.payment() == null ? null : gateway().payment(event.payment());
            if (payment != null && (!event.payment().equals(payment.id()) ||
                    event.providerOrder() != null && !event.providerOrder().equals(payment.orderId()))) return;
            String orderId = event.providerOrder() != null ? event.providerOrder() : payment.orderId();
            var local = ledger.forProvider(orderId);
            // A webhook can arrive before create returns. Keep it retryable while receipt recovery is pending.
            if (local.isPresent()) {
                var authoritative = gateway().order(orderId);
                ledger.record(local.get().id(), authoritative,
                        payment == null ? gateway().payments(orderId) : List.of(payment));
                processed = true;
            }
        } catch (PaymentGateway.Unavailable unavailable) {
            metric("webhook_retry");
        } finally {
            ledger.finishEvent(event.id(), processed);
        }
    }

    private void reconcile(BillingLedger.Order local) {
        try {
            if (local.providerOrder() != null) {
                ledger.record(local.id(), gateway().order(local.providerOrder()), gateway().payments(local.providerOrder()));
            } else {
                var matches = gateway().findByReceipt(local.id());
                if (matches.size() == 1) {
                    var provider = matches.getFirst();
                    ledger.link(local.id(), provider);
                    ledger.record(local.id(), gateway().order(provider.id()), gateway().payments(provider.id()));
                } else ledger.flag(local.id(), matches.isEmpty() ? "CREATE_UNCERTAIN" : "MULTIPLE_PROVIDER_ORDERS");
            }
            metric("reconciliation_checked");
        } catch (PaymentGateway.Unavailable | org.springframework.dao.DuplicateKeyException unavailable) {
            metric("reconciliation_retry");
        } finally {
            ledger.finishOrderCheck(local.id());
        }
    }

    private View view(BillingLedger.Order order) {
        boolean reopen = settings.checkoutEnabled() && order.providerOrder() != null && order.review() == null
                && "CHECKOUT_READY".equals(order.status());
        return new View(order.id(), order.draft(), order.code(), order.version(), order.amount(),
                order.currency(), order.hostingDays(), order.status(), reopen ? new Checkout(settings.keyId, order.providerOrder()) : null,
                order.created(), order.paid(), order.invitation(), ledger.fulfillment(order), order.review() != null);
    }

    private void requireBilling() {
        if (!settings.available()) throw BillingLedger.notFound();
    }

    private PaymentGateway gateway() { return gateways.getObject(); }
    private void metric(String outcome) { meters.counter("invitemagic.billing.events", "outcome", outcome).increment(); }
    private static boolean validPayment(String value) { return value != null && value.matches("pay_[A-Za-z0-9]{1,60}"); }
    private static boolean validOrder(String value) { return value != null && value.matches("order_[A-Za-z0-9]{1,58}"); }
    static ResponseStatusException badRequest() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment request"); }
}
