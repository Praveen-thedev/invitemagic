package com.invitemagic.billing;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Test classpath only. No network or real payment credentials. */
class FakePaymentGateway implements PaymentGateway {
    static final String KEY_SECRET = "synthetic-callback-secret";
    static final String WEBHOOK_SECRET = "synthetic-webhook-secret";
    final AtomicInteger creations = new AtomicInteger();
    final AtomicInteger loseNext = new AtomicInteger();
    final ConcurrentHashMap<String, Order> orders = new ConcurrentHashMap<>();
    final ConcurrentHashMap<String, Payment> evidence = new ConcurrentHashMap<>();
    private final boolean browser;

    FakePaymentGateway(boolean browser) { this.browser = browser; }

    @Override public Order create(String receipt, long amount, String currency) {
        creations.incrementAndGet();
        String id = "order_" + receipt.replace("-", "");
        var saved = new Order(id, receipt, amount, currency, "created");
        orders.put(id, saved);
        if (loseNext.getAndSet(0) == 1) throw new Unavailable();
        return saved;
    }

    @Override public List<Order> findByReceipt(String receipt) {
        return orders.values().stream().filter(order -> receipt.equals(order.receipt())).toList();
    }

    @Override public Order order(String id) {
        var value = orders.get(id);
        if (value == null) throw new Unavailable();
        if (payments(id).stream().anyMatch(payment -> List.of("captured","refunded").contains(payment.status())))
            return new Order(value.id(), value.receipt(), value.amount(), value.currency(), "paid");
        return value;
    }

    @Override public Payment payment(String id) {
        var result = evidence.get(id);
        if (result != null) return result;
        if (browser && id.matches("pay_[a-f0-9]{32}(?:A)?")) {
            var parent = orders.get("order_" + id.substring(4,36));
            if (parent != null) {
                var payment = new Payment(id, parent.id(), parent.amount(), "INR", id.endsWith("A") ? "authorized" : "captured", 0);
                evidence.put(id, payment);
                return payment;
            }
        }
        throw new Unavailable();
    }

    @Override public List<Payment> payments(String orderId) {
        return evidence.values().stream().filter(payment -> orderId.equals(payment.orderId())).sorted(java.util.Comparator.comparing(Payment::id)).toList();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestGateway {
        @Bean @Primary FakePaymentGateway fakePaymentGateway() { return new FakePaymentGateway(false); }
    }
}
