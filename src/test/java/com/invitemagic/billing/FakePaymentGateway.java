package com.invitemagic.billing;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

final class FakePaymentGateway implements PaymentGateway {
    static final String CALLBACK_SECRET="local-fixture-callback-key";
    static final String WEBHOOK_SECRET="local-fixture-webhook-key";
    final Map<String,Order> orders=new ConcurrentHashMap<>();
    final Map<String,Payment> ledger=new ConcurrentHashMap<>();
    final AtomicInteger calls=new AtomicInteger();
    volatile boolean loseCreateResponse;
    volatile boolean unavailable;

    @Override public String namespace() { return "FAKE_TEST"; }
    @Override public String publicKey() { return "rzp_test_browserfixture"; }
    @Override public Order create(String receipt,long amount) {
        calls.incrementAndGet();
        var order=new Order("order_"+receipt.replace("-",""),receipt,amount,"INR");
        orders.put(receipt,order);
        if(loseCreateResponse) throw new Unavailable();
        return order;
    }
    @Override public List<Order> byReceipt(String receipt) { return orders.containsKey(receipt)?List.of(orders.get(receipt)):List.of(); }
    @Override public Payment payment(String id) {
        if(unavailable) throw new Unavailable();
        var result=ledger.get(id);
        if(result!=null) return result;
        if(id.startsWith("pay_browser")) {
            String orderId="order_"+id.substring("pay_browser".length());
            var placed=orders.values().stream().filter(o->o.id().equals(orderId)).findFirst().orElseThrow(Unavailable::new);
            var captured=new Payment(id,orderId,placed.amount(),"INR","captured",0,true);
            ledger.put(id,captured);
            return captured;
        }
        throw new Unavailable();
    }
    @Override public List<Payment> payments(String order) {
        if(unavailable) throw new Unavailable();
        return ledger.values().stream().filter(p->p.order().equals(order)).toList();
    }
    @Override public boolean callback(String order,String payment,String signature) {
        return PaymentSignatures.matches(CALLBACK_SECRET,(order+"|"+payment).getBytes(StandardCharsets.UTF_8),signature);
    }
    @Override public boolean webhook(byte[] body,String signature) { return PaymentSignatures.matches(WEBHOOK_SECRET,body,signature); }
    static String signature(String secret,byte[] data) { return HexFormat.of().formatHex(PaymentSignatures.mac(secret,data)); }
    static String callbackSignature(String order,String payment) {
        return signature(CALLBACK_SECRET,(order+"|"+payment).getBytes(StandardCharsets.UTF_8));
    }
}

