package com.invitemagic.billing;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class PaymentSettingsTests {
    @Test void productionSettingsFailClosedForLiveKeysAndInvalidPackages() {
        String testKey="rzp_test_fixtureonly";
        String key="fixture-key-secret-only";
        String webhook="fixture-webhook-secret-only";
        assertThrows(IllegalArgumentException.class,()->settings("LIVE",testKey,key,webhook,null,List.of()));
        assertThrows(IllegalArgumentException.class,()->settings("TEST","rzp_live_fixtureonly",key,webhook,null,List.of()));
        assertThrows(IllegalArgumentException.class,()->settings("TEST",testKey,key,"",null,List.of()));
        assertThrows(IllegalArgumentException.class,()->settings("TEST",testKey,key,key,null,List.of()));
        assertThrows(IllegalArgumentException.class,()->settings("TEST",testKey,key,webhook,key,List.of()));
        assertThrows(IllegalArgumentException.class,()->settings("DISABLED",null,null,null,null,
                List.of(new BillingSettings.Plan("ROYAL",1,200,0))));
        assertThrows(IllegalArgumentException.class,()->settings("DISABLED",null,null,null,null,
                List.of(new BillingSettings.Plan("ESSENTIAL",1,0,0))));
        assertFalse(settings("TEST",testKey,key,webhook,null,List.of()).toString().contains(key));
    }

    @Test void razorpayUsesStoredOrderAndExactWebhookBytesWithIndependentRotation() {
        String key="fixture-key-secret-only";
        String webhook="fixture-webhook-secret-only";
        String previous="previous-fixture-webhook";
        try(var gateway=new RazorpayGateway(settings("TEST","rzp_test_fixtureonly",key,webhook,previous,List.of()),JsonMapper.builder().build())) {
            byte[] payload="{\n\"event\":\"payment.captured\"\n}".getBytes(StandardCharsets.UTF_8);
            assertTrue(gateway.webhook(payload,FakePaymentGateway.signature(webhook,payload)));
            assertTrue(gateway.webhook(payload,FakePaymentGateway.signature(previous,payload)));
            assertFalse(gateway.webhook(payload,FakePaymentGateway.signature(key,payload)));
            assertFalse(gateway.webhook("{}".getBytes(StandardCharsets.UTF_8),FakePaymentGateway.signature(webhook,payload)));
            String callback=FakePaymentGateway.signature(key,"order_original|pay_first".getBytes(StandardCharsets.UTF_8));
            assertTrue(gateway.callback("order_original","pay_first",callback));
            assertFalse(gateway.callback("order_other","pay_first",callback));
            assertFalse(gateway.callback("order_original","pay_other",callback));
        }
    }

    private static BillingSettings settings(String mode,String keyId,String key,String webhook,String previous,List<BillingSettings.Plan> plans) {
        return new BillingSettings(mode,false,false,keyId,key,webhook,previous,plans);
    }
}

