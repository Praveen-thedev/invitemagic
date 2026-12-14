package com.invitemagic.billing;

import com.invitemagic.InvitemagicApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

/** Exercises the production reconciler using only in-memory evidence on the restored synthetic instance. */
public class ReconcileRestoredPayment {
    public static void main(String[] args) throws Exception {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        String server = UUID.fromString(args[0]).toString();
        Path root = Path.of(args[1]).toRealPath();
        String order = UUID.fromString(args[2]).toString();
        require(url != null && url.matches("jdbc:mysql://127\\.0\\.0\\.1:13385/invite_recovery_[a-f0-9]{16}\\?serverTimezone=UTC"),
                "Unexpected reconciliation destination");
        require(Files.isRegularFile(root.resolve(".restore.complete")), "Expected a completed disposable restore");
        try (var connection = DriverManager.getConnection(url, "root", "");
             var statement = connection.createStatement();
             var identity = statement.executeQuery("SELECT @@server_uuid,@@datadir")) {
            require(identity.next() && server.equals(identity.getString(1))
                            && root.resolve("mysql").toRealPath().equals(Path.of(identity.getString(2)).toRealPath()),
                    "Unexpected reconciliation server identity");
        }
        var app = new SpringApplication(InvitemagicApplication.class, BillingFixture.class);
        try (var context = app.run("--app.billing.mode=DISABLED", "--app.billing.checkout-enabled=false")) {
            var db = context.getBean(JdbcTemplate.class);
            var gateway = context.getBean(FakePaymentGateway.class);
            var recovery = context.getBean(BillingRecovery.class);
            require(!context.getBean(BillingService.class).packages().checkoutAvailable(),
                    "Reconciliation requires checkout to remain paused");
            var row = db.queryForMap("SELECT provider_order,amount,currency,benefits FROM billing_orders"
                    + " WHERE id=? AND provider='FAKE_TEST' AND state IN ('CHECKOUT_READY','PENDING')", order);
            String providerOrder = Objects.requireNonNull((String) row.get("provider_order"));
            long amount = ((Number) row.get("amount")).longValue();
            int grants = Integer.bitCount(((Number) row.get("benefits")).intValue());
            require(grants > 0 && count(db, "billing_grants", order) == 0
                    && count(db, "billing_attempts", order) == 0, "Pending order already has settlement state");
            var payment = new PaymentGateway.Payment("pay_restorefixture", providerOrder, amount,
                    (String) row.get("currency"), "captured", 0, true);
            gateway.ledger.put(payment.id(), payment);
            makeDue(db, order);
            // Prove that Spring scheduled recovery after restart, before forcing a replay.
            long started = System.nanoTime();
            while (!"PAID".equals(db.queryForObject("SELECT state FROM billing_orders WHERE id=?", String.class, order))) {
                require(System.nanoTime() - started < Duration.ofSeconds(45).toNanos(),
                        "Scheduled reconciliation did not settle the pending order");
                Thread.sleep(250);
            }
            System.out.println("PASS scheduled recovery settled the restored order with checkout paused");
            makeDue(db, order);
            recovery.tick();
            require("PAID".equals(db.queryForObject("SELECT state FROM billing_orders WHERE id=?", String.class, order))
                            && payment.id().equals(db.queryForObject("SELECT settled_payment FROM billing_orders WHERE id=?", String.class, order))
                            && count(db, "billing_grants", order) == grants
                            && count(db, "billing_attempts", order) == 1 && gateway.calls.get() == 0,
                    "Reconciliation replay failed to preserve a single settlement and its grants");
            System.out.println("PASS restored pending payment reconciled twice with one settlement, expected grants and zero provider creates");
        }
    }

    private static void makeDue(JdbcTemplate db, String order) {
        db.update("UPDATE billing_orders SET next_check=UTC_TIMESTAMP(6) WHERE id=?", order);
    }

    private static int count(JdbcTemplate db, String table, String order) {
        return Objects.requireNonNull(db.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE order_id=?",
                Integer.class, order));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
