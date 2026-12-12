package com.invitemagic.billing;

import java.util.List;

interface PaymentGateway {
    record Order(String id,String receipt,long amount,String currency) {}
    record Payment(String id,String order,long amount,String currency,String state,long refunded,boolean captured) {}
    String namespace();
    String publicKey();
    Order create(String receipt,long amount);
    List<Order> byReceipt(String receipt);
    Payment payment(String id);
    List<Payment> payments(String order);
    boolean callback(String order,String payment,String signature);
    boolean webhook(byte[] body,String signature);

    /** No provider details enter application logs or HTTP responses. */
    class Unavailable extends RuntimeException {}
}

