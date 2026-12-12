package com.invitemagic.billing;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class RazorpayGateway implements PaymentGateway, AutoCloseable {
    private static final int MAX_RESPONSE=512*1024;
    private final BillingSettings settings;
    private final JsonMapper json;
    private final String authorization;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    RazorpayGateway(BillingSettings settings,JsonMapper json) {
        this.settings=settings;
        this.json=json;
        this.authorization="Basic "+Base64.getEncoder().encodeToString(
                (settings.keyId()+":"+settings.keySecret()).getBytes(StandardCharsets.UTF_8));
    }

    @Override public String namespace() { return "RAZORPAY_TEST"; }
    @Override public void close() { client.close(); }
    @Override public String publicKey() { return settings.keyId(); }
    @Override public Order create(String receipt,long amount) {
        return order(send("/orders",Map.of("receipt",receipt,"amount",amount,"currency","INR","partial_payment",false)));
    }
    @Override public List<Order> byReceipt(String receipt) {
        if(!receipt.matches("[0-9a-f-]{36}")) throw new Unavailable();
        var entries=new ArrayList<Order>();
        for(var item:items(send("/orders?receipt="+receipt+"&count=10",null),10)) entries.add(order(item));
        return entries;
    }
    @Override public Payment payment(String id) { return payment(send("/payments/"+identifier(id,"pay_"),null)); }
    @Override public List<Payment> payments(String order) {
        var entries=new ArrayList<Payment>();
        for(var item:items(send("/orders/"+identifier(order,"order_")+"/payments",null),100)) entries.add(payment(item));
        return entries;
    }

    @Override public boolean callback(String order,String payment,String signature) {
        return PaymentSignatures.matches(settings.keySecret(),(order+"|"+payment).getBytes(StandardCharsets.US_ASCII),signature);
    }
    @Override public boolean webhook(byte[] body,String signature) {
        return PaymentSignatures.matches(settings.webhookSecret(),body,signature)
                | PaymentSignatures.matches(settings.previousWebhookSecret(),body,signature);
    }

    private JsonNode send(String path,Map<String,Object> body) {
        var request=HttpRequest.newBuilder(URI.create("https://api.razorpay.com/v1"+path))
                .timeout(Duration.ofSeconds(9)).header("Authorization",authorization).header("Accept","application/json");
        if(body!=null) request.header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
        try {
            // The bounded subscriber applies to chunked responses and remains under the request deadline.
            var response=client.send(request.build(),HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(),MAX_RESPONSE));
            if(response.statusCode()!=200 && response.statusCode()!=201) throw new Unavailable();
            return json.readTree(response.body());
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable();
        } catch(IOException | tools.jackson.core.JacksonException e) {
            throw new Unavailable();
        }
    }

    private static JsonNode items(JsonNode root,int limit) {
        var items=root.path("items");
        if(!items.isArray() || items.size()>limit) throw new Unavailable();
        return items;
    }
    private static Order order(JsonNode node) {
        return new Order(identifier(node.path("id").asString(""),"order_"),node.path("receipt").asString(""),
                integer(node,"amount"),node.path("currency").asString(""));
    }
    private static Payment payment(JsonNode node) {
        return new Payment(identifier(node.path("id").asString(""),"pay_"),identifier(node.path("order_id").asString(""),"order_"),
                integer(node,"amount"),node.path("currency").asString(""),node.path("status").asString(""),
                integer(node,"amount_refunded"),node.path("captured").isBoolean() && node.path("captured").asBoolean());
    }
    private static long integer(JsonNode node,String field) {
        var value=node.path(field);
        if(!value.isIntegralNumber() || !value.canConvertToLong()) throw new Unavailable();
        return value.asLong();
    }
    static String identifier(String id,String prefix) {
        if(id==null || !id.matches(prefix+"[A-Za-z0-9]{1,52}")) throw new Unavailable();
        return id;
    }
}

