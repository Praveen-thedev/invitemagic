package com.invitemagic.billing;

import java.util.List;

public interface PaymentGateway {
    record Order(String id, String receipt, long amount, String currency, String status) {}
    record Payment(String id, String orderId, long amount, String currency, String status, long refunded) {}

    Order create(String receipt, long amount, String currency);
    List<Order> findByReceipt(String receipt);
    Order order(String id);
    Payment payment(String id);
    List<Payment> payments(String orderId);

    final class Unavailable extends RuntimeException {
        public Unavailable() { super("Provider response unavailable"); }
    }
}
