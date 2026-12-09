package com.invitemagic.billing;

import com.invitemagic.invitation.generation.GenerationRequest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static com.invitemagic.billing.BillingSettings.Feature;

@Repository
class BillingLedger {
    static final int MAX_CHECKS = 12;
    record Order(String id, String draft, long owner, String code, int version, long amount, String currency,
                 String benefits, int hostingDays, String providerOrder, String status, String payment,
                 String review, Instant created, Instant paid, Long invitation, String fulfillment, String videoState) {}
    record Reservation(Order order, boolean create) {}
    record Event(String id, String digest, String type, String providerOrder, String payment) {}
    private static final String SELECT = """
            SELECT o.*, d.invitation_id, d.status AS draft_status, v.status AS video_status
            FROM billing_orders o JOIN invitation_studio_drafts d ON d.id=o.draft_id
            LEFT JOIN cinematic_render_jobs v ON v.id=d.video_job_id AND v.invitation_id=d.invitation_id
            """;
    private final JdbcClient db;

    BillingLedger(JdbcClient db) { this.db = db; }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Reservation reserve(long owner, UUID draft, UUID key, long revision, BillingSettings.Package offer) {
        var scope = db.sql("""
                SELECT d.revision, d.status FROM invitation_studio_drafts d
                JOIN billing_projects p ON p.draft_id=d.id AND p.customer_id=d.customer_id
                WHERE d.id=? AND d.customer_id=? FOR UPDATE
                """).params(draft.toString(), owner)
                .query((row, i) -> row.getLong(1) == revision && "DRAFT".equals(row.getString(2)))
                .optional().orElseThrow(BillingLedger::notFound);
        String fingerprint = draft + "|" + offer.code() + "|" + offer.version();
        var keyed = replay(owner, key, draft, offer.code(), offer.version());
        if (keyed.isPresent()) return new Reservation(keyed.get(), false);
        if (!scope) throw conflict("Review the current draft before checkout");
        Order existing = forDraft(draft.toString(), owner).orElse(null);
        if (existing != null && (!existing.code().equals(offer.code()) || existing.version() != offer.version()))
            throw conflict("This project already has a different order");
        if (existing == null) {
            String id = UUID.randomUUID().toString();
            String benefits = String.join(",", offer.features().stream().map(Feature::name).toList());
            db.sql("""
                    INSERT INTO billing_orders(id,draft_id,customer_id,package_code,package_version,amount,currency,
                        benefits,hosting_days,status,created_at,next_check_at)
                    VALUES (?,?,?,?,?,?,?,?,?,'CREATING',UTC_TIMESTAMP(6),DATE_ADD(UTC_TIMESTAMP(6),INTERVAL 45 SECOND))
                    """).params(id, draft.toString(), owner, offer.code(), offer.version(), offer.amount(), offer.currency(),
                        benefits, offer.hostingDays()).update();
            bind(owner, key, id, fingerprint);
            return new Reservation(owned(id, owner), true);
        }
        bind(owner, key, existing.id(), fingerprint);
        return new Reservation(existing, false);
    }

    Optional<Order> replay(long owner, UUID key, UUID draft, String code, int version) {
        var keyed = db.sql("SELECT order_id,fingerprint FROM billing_requests WHERE customer_id=? AND request_key=?")
                .params(owner, key.toString()).query((row,i)->List.of(row.getString(1),row.getString(2))).optional();
        if (keyed.isEmpty()) return Optional.empty();
        if (!(draft + "|" + code + "|" + version).equals(keyed.get().get(1)))
            throw conflict("Payment key was used for another purchase");
        return Optional.of(owned(keyed.get().getFirst(), owner));
    }

    private void bind(long owner, UUID key, String id, String fingerprint) {
        try {
            db.sql("INSERT INTO billing_requests(customer_id,request_key,order_id,fingerprint) VALUES (?,?,?,?)")
                    .params(owner, key.toString(), id, fingerprint).update();
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw conflict("Payment key was used for another purchase");
        }
    }

    Order owned(String id, long owner) {
        return db.sql(SELECT + " WHERE o.id=? AND o.customer_id=?").params(id, owner)
                .query(BillingLedger::map).optional().orElseThrow(BillingLedger::notFound);
    }

    Optional<Order> forDraft(String draft, long owner) {
        return db.sql(SELECT + " WHERE o.draft_id=? AND o.customer_id=?").params(draft, owner)
                .query(BillingLedger::map).optional();
    }

    List<Order> history(long owner, int page) {
        return db.sql(SELECT + " WHERE o.customer_id=? ORDER BY o.created_at DESC,o.id DESC LIMIT 21 OFFSET ?")
                .params(owner, page * 20).query(BillingLedger::map).list();
    }

    String fulfillment(Order order) {
        if ("FAILED".equals(order.videoState())) return "FAILED";
        if (!"SUBMITTING".equals(order.fulfillment()) || order.invitation() != null) return order.fulfillment();
        String key = GenerationRequest.keyHash(GenerationRequest.studioKey(UUID.fromString(order.draft())), true);
        boolean failed = db.sql("""
                SELECT EXISTS(SELECT 1 FROM invitation_generation_operations
                    WHERE customer_id=? AND key_hash=? AND state='FAILED')
                """).params(order.owner(), key).query(Boolean.class).single();
        return failed ? "FAILED" : order.fulfillment();
    }

    Optional<Order> forProvider(String providerOrder) {
        return db.sql(SELECT + " WHERE o.provider='RAZORPAY' AND o.provider_mode='TEST' AND o.provider_order=?")
                .param(providerOrder).query(BillingLedger::map).optional();
    }

    @Transactional
    void link(String id, PaymentGateway.Order provider) {
        var local = locked(id);
        if (!matches(local, provider)) {
            flag(id, "ORDER_MISMATCH");
        } else if (local.providerOrder() == null || local.providerOrder().equals(provider.id())) {
            db.sql("""
                    UPDATE billing_orders SET provider_order=?,status=CASE WHEN status IN ('CREATING','REVIEW_REQUIRED')
                        AND accepted_payment IS NULL AND (review_reason IS NULL OR review_reason IN ('CREATE_UNCERTAIN','RECONCILE_LIMIT'))
                        THEN 'CHECKOUT_READY' ELSE status END,
                        review_reason=CASE WHEN review_reason IN ('CREATE_UNCERTAIN','RECONCILE_LIMIT') THEN NULL ELSE review_reason END
                    WHERE id=?
                    """).params(provider.id(), id).update();
        } else flag(id, "MULTIPLE_PROVIDER_ORDERS");
    }

    @Transactional
    void record(String id, PaymentGateway.Order provider, List<PaymentGateway.Payment> payments) {
        var local = locked(id);
        if (!matches(local, provider) || !provider.id().equals(local.providerOrder())) {
            flag(id, "ORDER_MISMATCH");
            return;
        }
        if ("paid".equals(provider.status())) markPending(id);
        for (var payment : payments) {
            if (!provider.id().equals(payment.orderId()) || local.amount() != payment.amount()
                    || !local.currency().equals(payment.currency()) || payment.refunded() > payment.amount()) {
                flag(id, "PAYMENT_MISMATCH");
                continue;
            }
            String status = payment.status().toUpperCase(java.util.Locale.ROOT);
            if (!List.of("CREATED", "AUTHORIZED", "CAPTURED", "FAILED", "REFUNDED").contains(status)) continue;
            db.sql("""
                    INSERT INTO billing_payments(payment_id,order_id,amount,currency,status,observed_at)
                    VALUES (?,?,?,?,?,UTC_TIMESTAMP(6))
                    ON DUPLICATE KEY UPDATE status=CASE
                        WHEN billing_payments.order_id <> VALUES(order_id) THEN billing_payments.status
                        WHEN billing_payments.status='REFUNDED' THEN 'REFUNDED'
                        WHEN billing_payments.status='CAPTURED' AND VALUES(status)<>'REFUNDED' THEN 'CAPTURED'
                        ELSE VALUES(status) END
                    """).params(payment.id(), id, payment.amount(), payment.currency(), status).update();
            String paymentOwner = db.sql("SELECT order_id FROM billing_payments WHERE provider='RAZORPAY' AND provider_mode='TEST' AND payment_id=?")
                    .param(payment.id()).query(String.class).single();
            if (!id.equals(paymentOwner)) {
                flag(id, "PAYMENT_REUSED");
                continue;
            }
            if (payment.refunded() > 0) {
                db.sql("""
                        INSERT INTO billing_refund_observations(payment_id,cumulative_amount,observed_at)
                        VALUES (?,?,UTC_TIMESTAMP(6))
                        ON DUPLICATE KEY UPDATE cumulative_amount=billing_refund_observations.cumulative_amount
                        """).params(payment.id(), payment.refunded()).update();
                flag(id, "REFUND_OBSERVED");
            }
            boolean previouslyRefunded = db.sql("""
                    SELECT EXISTS(SELECT 1 FROM billing_refund_observations
                    WHERE provider='RAZORPAY' AND provider_mode='TEST' AND payment_id=?)
                    """).param(payment.id()).query(Boolean.class).single();
            if ("CAPTURED".equals(status) && !previouslyRefunded && "paid".equals(provider.status())) {
                String accepted = locked(id).payment();
                if (accepted == null) {
                    db.sql("""
                            UPDATE billing_orders SET status='PAID',accepted_payment=?,paid_at=UTC_TIMESTAMP(6) WHERE id=?
                            """).params(payment.id(), id).update();
                    for (String feature : local.benefits().split(",")) {
                        db.sql("""
                                INSERT INTO billing_grants(order_id,capability,expires_at)
                                VALUES (?,?,CASE WHEN ? THEN DATE_ADD(UTC_TIMESTAMP(6),INTERVAL ? DAY) ELSE NULL END)
                                """).params(id, feature, Feature.WEBSITE.name().equals(feature), local.hostingDays()).update();
                    }
                } else if (!accepted.equals(payment.id())) flag(id, "MULTIPLE_CAPTURES");
            } else if ("AUTHORIZED".equals(status)) markPending(id);
        }
    }

    void markPending(String id) {
        db.sql("UPDATE billing_orders SET status='PENDING' WHERE id=? AND status='CHECKOUT_READY'")
                .param(id).update();
    }

    void flag(String id, String reason) {
        db.sql("""
                UPDATE billing_orders SET review_reason=?,status=CASE WHEN accepted_payment IS NULL THEN 'REVIEW_REQUIRED'
                    ELSE 'PAID' END WHERE id=? AND (review_reason IS NULL OR review_reason IN ('CREATE_UNCERTAIN','RECONCILE_LIMIT'))
                """).params(reason, id).update();
    }

    Optional<Order> claimOrder() {
        var id = db.sql("SELECT id FROM billing_orders WHERE next_check_at<=UTC_TIMESTAMP(6) ORDER BY next_check_at,id LIMIT 1")
                .query(String.class).optional();
        if (id.isEmpty()) return Optional.empty();
        int changed = db.sql("""
                UPDATE billing_orders SET checks=checks+1, next_check_at=DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 4 MINUTE)
                WHERE id=? AND next_check_at<=UTC_TIMESTAMP(6)
                """).param(id.get()).update();
        return changed == 0 ? Optional.empty() : db.sql(SELECT + " WHERE o.id=?").param(id.get()).query(BillingLedger::map).optional();
    }

    void finishOrderCheck(String id) {
        db.sql("""
                UPDATE billing_orders SET next_check_at=CASE WHEN checks>=? OR accepted_payment IS NOT NULL THEN NULL
                    ELSE DATE_ADD(UTC_TIMESTAMP(6), INTERVAL LEAST(360, checks*checks) MINUTE) END,
                    review_reason=CASE WHEN checks>=? AND accepted_payment IS NULL
                        THEN COALESCE(review_reason,'RECONCILE_LIMIT') ELSE review_reason END,
                    status=CASE WHEN checks>=? AND accepted_payment IS NULL THEN 'REVIEW_REQUIRED' ELSE status END
                WHERE id=?
                """).params(MAX_CHECKS, MAX_CHECKS, MAX_CHECKS, id).update();
    }

    @Transactional
    void receive(Event event) {
        db.sql("""
                INSERT INTO billing_webhooks(event_id,payload_digest,event_type,provider_order,payment_id,received_at,next_check_at)
                VALUES (?,?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                ON DUPLICATE KEY UPDATE event_id=billing_webhooks.event_id
                """).params(event.id(), event.digest(), event.type(), event.providerOrder(), event.payment()).update();
        var original = db.sql("SELECT payload_digest FROM billing_webhooks WHERE provider='RAZORPAY' AND provider_mode='TEST' AND event_id=?")
                .param(event.id()).query(String.class).optional();
        if (original.isPresent() && !original.get().equals(event.digest())) throw conflict("Webhook event identity conflict");
    }

    Optional<Event> claimEvent() {
        var event = db.sql("""
                SELECT event_id,payload_digest,event_type,provider_order,payment_id FROM billing_webhooks
                WHERE status='PENDING' AND next_check_at<=UTC_TIMESTAMP(6) ORDER BY next_check_at,event_id LIMIT 1
                """).query((r,i)->new Event(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5))).optional();
        if (event.isEmpty()) return event;
        int updated = db.sql("""
                UPDATE billing_webhooks SET checks=checks+1,next_check_at=DATE_ADD(UTC_TIMESTAMP(6),INTERVAL 4 MINUTE)
                WHERE event_id=? AND status='PENDING' AND next_check_at<=UTC_TIMESTAMP(6)
                """).param(event.get().id()).update();
        return updated == 0 ? Optional.empty() : event;
    }

    void finishEvent(String id, boolean processed) {
        db.sql("""
                UPDATE billing_webhooks SET status=CASE WHEN ? THEN 'PROCESSED' WHEN checks>=? THEN 'REVIEW' ELSE 'PENDING' END,
                    next_check_at=DATE_ADD(UTC_TIMESTAMP(6),INTERVAL LEAST(360,checks*checks) MINUTE)
                WHERE event_id=? AND status='PENDING'
                """).params(processed, MAX_CHECKS, id).update();
    }

    private Order locked(String id) {
        db.sql("SELECT id FROM billing_orders WHERE id=? FOR UPDATE").param(id).query(String.class).single();
        return db.sql(SELECT + " WHERE o.id=?").param(id).query(BillingLedger::map).single();
    }

    private static boolean matches(Order local, PaymentGateway.Order provider) {
        return local.id().equals(provider.receipt()) && local.amount() == provider.amount()
                && local.currency().equals(provider.currency());
    }

    private static Order map(ResultSet r, int row) throws SQLException {
        var paid = r.getTimestamp("paid_at");
        return new Order(r.getString("id"),r.getString("draft_id"),r.getLong("customer_id"),r.getString("package_code"),
                r.getInt("package_version"),r.getLong("amount"),r.getString("currency"),r.getString("benefits"),
                r.getInt("hosting_days"),r.getString("provider_order"),r.getString("status"),r.getString("accepted_payment"),
                r.getString("review_reason"),r.getTimestamp("created_at").toInstant(),paid == null ? null : paid.toInstant(),
                r.getObject("invitation_id",Long.class),r.getString("draft_status"),r.getString("video_status"));
    }

    static ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment order not found"); }
    static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
}
