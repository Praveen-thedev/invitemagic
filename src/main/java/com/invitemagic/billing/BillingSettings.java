package com.invitemagic.billing;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.billing")
public record BillingSettings(String mode, boolean checkoutEnabled, boolean required, String keyId,
        String keySecret, String webhookSecret, String previousWebhookSecret, List<Plan> plans) {
    public enum Capability {
        CARD(1), VIDEO(2), PREMIUM_TEMPLATE(4), PERSONALIZATION(8), WEBSITE(16), RSVP(32);
        final int bit;
        Capability(int bit) { this.bit=bit; }
    }

    public record Plan(String code,int version,long amount,int hostingDays) {
        int mask() {
            return switch(code) {
                case "ESSENTIAL" -> 1;
                case "PREMIUM" -> 1|2|4;
                case "ROYAL" -> 1|2|4|8|16|32;
                default -> throw new IllegalArgumentException("Invalid billing plan");
            };
        }
        List<Capability> capabilities() {
            return java.util.Arrays.stream(Capability.values()).filter(c->(mask()&c.bit)!=0).toList();
        }
    }

    public BillingSettings {
        mode=mode==null?"DISABLED":mode;
        plans=plans==null?List.of():List.copyOf(plans);
        if(!List.of("DISABLED","TEST").contains(mode)) throw new IllegalArgumentException("Only Razorpay test mode is supported");
        if(mode.equals("TEST") && (keyId==null || !keyId.matches("rzp_test_[A-Za-z0-9]{6,64}")
                || !secret(keySecret) || !secret(webhookSecret) || keySecret.equals(webhookSecret)
                || (previousWebhookSecret!=null && !previousWebhookSecret.isBlank()
                    && (!secret(previousWebhookSecret) || keySecret.equals(previousWebhookSecret)))))
            throw new IllegalArgumentException("Complete and distinct Razorpay test credentials are required");
        if((checkoutEnabled || required) && plans.isEmpty()) throw new IllegalArgumentException("Configure billing packages");
        if(plans.stream().map(Plan::code).distinct().count()!=plans.size()
                || plans.stream().anyMatch(p->p.code()==null || !List.of("ESSENTIAL","PREMIUM","ROYAL").contains(p.code())
                    || p.version()<1 || p.amount()<100 || p.amount()>100000000
                    || (p.code().equals("ROYAL")?(p.hostingDays()<1 || p.hostingDays()>730):p.hostingDays()!=0)))
            throw new IllegalArgumentException("Invalid billing package configuration");
    }

    private static boolean secret(String value) { return value!=null && value.length()>=16 && value.length()<=256 && !value.isBlank(); }

    @Override public String toString() { return "BillingSettings[mode="+mode+", checkoutEnabled="+checkoutEnabled+", required="+required+"]"; }
}

