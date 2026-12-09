package com.invitemagic.billing;

import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class BillingSettings {
    public enum Feature { CARD, VIDEO, PREMIUM, PERSONALIZE, WEBSITE, RSVP }
    public record Package(String code, int version, long amount, String currency, List<Feature> features, int hostingDays) {}
    private final boolean test;
    private final boolean checkout;
    private final List<Package> packages;
    final String keyId;
    final String keySecret;
    final String webhookSecret;
    final String previousWebhookSecret;

    BillingSettings(@Value("${app.billing.mode:disabled}") String mode,
            @Value("${app.billing.checkout-enabled:false}") boolean checkout,
            @Value("${app.billing.package-version:0}") int version,
            @Value("${app.billing.essential-paise:0}") long essential,
            @Value("${app.billing.premium-paise:0}") long premium,
            @Value("${app.billing.royal-paise:0}") long royal,
            @Value("${app.billing.royal-hosting-days:0}") int hostingDays,
            @Value("${app.billing.key-id:}") String keyId,
            @Value("${app.billing.key-secret:}") String keySecret,
            @Value("${app.billing.webhook-secret:}") String webhookSecret,
            @Value("${app.billing.previous-webhook-secret:}") String previousWebhookSecret) {
        if (!Set.of("disabled", "test").contains(mode)) throw new IllegalStateException("Billing supports disabled and test modes");
        test = mode.equals("test");
        if (checkout && !test) throw new IllegalStateException("Checkout requires test mode");
        if (test && (!keyId.matches("rzp_test_[A-Za-z0-9]+") || keySecret.isBlank() ||
                webhookSecret.isBlank() || webhookSecret.equals(keySecret) || keySecret.equals(previousWebhookSecret))) {
            throw new IllegalStateException("Razorpay test keys and a separate webhook secret are required");
        }
        if (checkout && (version < 1 || essential < 100 || premium <= essential || royal <= premium ||
                royal > 100_000_000 || hostingDays < 1 || hostingDays > 730)) {
            throw new IllegalStateException("Configure the package version, INR minor units and Royal hosting duration");
        }
        this.checkout = checkout;
        this.keyId = keyId;
        this.keySecret = keySecret;
        this.webhookSecret = webhookSecret;
        this.previousWebhookSecret = previousWebhookSecret;
        packages = !checkout ? List.of() : List.of(
                new Package("ESSENTIAL", version, essential, "INR", List.of(Feature.CARD), 0),
                new Package("PREMIUM", version, premium, "INR", List.of(Feature.CARD, Feature.VIDEO, Feature.PREMIUM), 0),
                new Package("ROYAL", version, royal, "INR", List.of(Feature.values()), hostingDays));
    }

    public boolean available() { return test; }
    public boolean checkoutEnabled() { return checkout; }
    public List<Package> packages() { return packages; }
}
