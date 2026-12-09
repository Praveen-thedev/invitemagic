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
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnProperty(name = "app.billing.mode", havingValue = "test")
final class RazorpayGateway implements PaymentGateway {
    private static final String API = "https://api.razorpay.com/v1/";
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final String authorization;
    private final JsonMapper json;

    RazorpayGateway(BillingSettings settings, JsonMapper json) {
        authorization = "Basic " + Base64.getEncoder().encodeToString(
                (settings.keyId + ":" + settings.keySecret).getBytes(StandardCharsets.UTF_8));
        this.json = json;
    }

    @Override public Order create(String receipt, long amount, String currency) {
        return readOrder(request("orders", json.writeValueAsString(Map.of(
                "receipt", receipt, "amount", amount, "currency", currency, "partial_payment", false))));
    }

    @Override public List<Order> findByReceipt(String receipt) {
        var matches = new ArrayList<Order>();
        for (var item : items(request("orders?count=20&receipt=" + id(receipt, "[a-f0-9-]{36}"), null))) {
            var candidate = readOrder(item);
            if (receipt.equals(candidate.receipt())) matches.add(candidate);
        }
        return matches;
    }

    @Override public Order order(String id) { return readOrder(request("orders/" + orderId(id), null)); }

    @Override public Payment payment(String id) {
        return readPayment(request("payments/" + id(id, "pay_[A-Za-z0-9]{1,60}"), null));
    }

    @Override public List<Payment> payments(String orderId) {
        var payments = new ArrayList<Payment>();
        for (var item : items(request("orders/" + orderId(orderId) + "/payments", null)))
            payments.add(readPayment(item));
        return payments;
    }

    private JsonNode request(String path, String body) {
        var builder = HttpRequest.newBuilder(URI.create(API + path)).timeout(Duration.ofSeconds(8))
                .header("Authorization", authorization).header("Accept", "application/json");
        if (body != null) builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        try {
            var result = client.send(builder.build(),
                    HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(), 256 * 1024));
            if (result.statusCode() < 200 || result.statusCode() >= 300) throw new Unavailable();
            return json.readTree(result.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable();
        } catch (IOException | tools.jackson.core.JacksonException e) {
            throw new Unavailable();
        }
    }

    private static JsonNode items(JsonNode envelope) {
        var items = envelope.path("items");
        if (!items.isArray() || items.size() > 100) throw new Unavailable();
        return items;
    }

    private static String orderId(String value) { return id(value, "order_[A-Za-z0-9]{1,58}"); }

    private static String id(String value, String pattern) {
        if (!value.matches(pattern)) throw new Unavailable();
        return value;
    }

    private static Order readOrder(JsonNode row) {
        return new Order(orderId(row.path("id").asText()), row.path("receipt").asText(),
                money(row, "amount"), row.path("currency").asText(), row.path("status").asText());
    }

    private static Payment readPayment(JsonNode row) {
        return new Payment(id(row.path("id").asText(), "pay_[A-Za-z0-9]{1,60}"),
                orderId(row.path("order_id").asText()), money(row, "amount"), row.path("currency").asText(),
                row.path("status").asText(), money(row, "amount_refunded"));
    }

    private static long money(JsonNode row, String key) {
        var value = row.path(key);
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() < 0) throw new Unavailable();
        return value.asLong();
    }
}
