package com.invitemagic.billing;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.InvitemagicApplication;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(classes = InvitemagicApplication.class, properties = {
        "app.billing.mode=test", "app.billing.checkout-enabled=true", "app.billing.package-version=1",
        "app.billing.essential-paise=29900", "app.billing.premium-paise=79900", "app.billing.royal-paise=149900",
        "app.billing.royal-hosting-days=30", "app.billing.key-id=rzp_test_Fixture",
        "app.billing.key-secret=synthetic-callback-secret", "app.billing.webhook-secret=synthetic-webhook-secret",
        "app.billing.reconcile-initial-ms=900000"
})
@ContextConfiguration(initializers = AuthTestInitializer.class)
@Import(FakePaymentGateway.TestGateway.class)
class BillingIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    @Autowired JsonMapper json;
    @Autowired JdbcClient db;
    @Autowired FakePaymentGateway gateway;
    @Autowired BillingService service;
    @Autowired ProjectEntitlements entitlements;
    private MockMvc mvc;
    record Draft(String id, long revision, String fingerprint) {}
    private static final Map<String,Object> CARD = Map.of("brideName","Asha","groomName","Dev","weddingDate","2099-02-15",
            "venue","Palace","city","Jaipur","templateCode","ROYAL_GOLD","language","en");

    @BeforeEach void connect() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
    }

    @Test void checkoutRequiresOwnedDraftAndCapturedPaymentAndGrantsOnceDespiteRaces() throws Exception {
        String owner = customer(), stranger = customer();
        var draft = review(owner);
        expect(401, get("/api/v1/orders"), null);
        expect(404, get(studio(draft) + "/entitlements"), stranger);
        expect(402, body(post(studio(draft) + "/finalize").header("Idempotency-Key", UUID.randomUUID()),
                Map.of("revision",draft.revision(),"fingerprint",draft.fingerprint())),owner);
        expect(402, body(post("/api/v1/invitations").header("Idempotency-Key",UUID.randomUUID()), CARD), owner);

        int before = gateway.creations.get();
        String key = UUID.randomUUID().toString();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(()->create(owner,draft,key,200));
            var second = workers.submit(()->create(owner,draft,UUID.randomUUID().toString(),200));
            var a = first.get();
            var b = second.get();
            assertEquals(a.path("id"), b.path("id"));
        }
        assertEquals(before + 1, gateway.creations.get());
        var order = create(owner,draft,key,200);
        assertEquals(29900, order.path("amount").asInt());
        String id = order.path("id").asText(), path = "/api/v1/orders/" + id;
        String provider = order.path("checkout").path("providerOrder").asText();
        String payment = "pay_" + UUID.randomUUID().toString().replace("-", "");
        expect(404,get(path),stranger);
        expect(404,callback(path,provider,payment,FakePaymentGateway.KEY_SECRET),stranger);
        expect(400,callback(path,provider,payment,"bad"),owner);
        expect(400,body(post("/api/v1/orders").header("Idempotency-Key", UUID.randomUUID()),
                Map.of("project",draft.id(),"revision",draft.revision(),"packageCode","ESSENTIAL","version",1,"amount",1)),owner);

        gateway.evidence.put(payment,new PaymentGateway.Payment(payment,provider,29900,"INR","authorized",0));
        assertEquals("PENDING",expect(200,callback(path,provider,payment,FakePaymentGateway.KEY_SECRET),owner).path("status").asText());
        assertEquals(0,grants(id));
        byte[] raw = event(provider, payment);
        expect(400,webhook("evt_invalid", raw,"0".repeat(64)),null);
        String signature = sign(FakePaymentGateway.WEBHOOK_SECRET,raw);
        expect(204,webhook("evt_"+id,raw,signature),null);
        expect(204,webhook("evt_"+id,raw,signature),null);
        expect(204,webhook("evt_replayed_"+id,raw,signature),null);
        gateway.evidence.put(payment,new PaymentGateway.Payment(payment,provider,29900,"INR","captured",0));
        try (var workers = Executors.newFixedThreadPool(2)) {
            var callback = workers.submit(()->expect(200,callback(path,provider,payment,FakePaymentGateway.KEY_SECRET),owner));
            var inbox = workers.submit(service::process);
            assertEquals("PAID", callback.get().path("status").asText());
            inbox.get();
        }
        assertEquals(1,grants(id));
        assertEquals("PAID",expect(200,get(path),owner).path("status").asText());
        var submitted=expect(202,body(post(studio(draft)+"/finalize").header("Idempotency-Key", UUID.randomUUID()),
                Map.of("revision",draft.revision(),"fingerprint",draft.fingerprint())),owner);
        long invitation=submitted.path("invitationId").asLong();
        assertTrue(invitation>0);
        assertEquals(200,mvc.perform(get("/api/v1/invitations/"+invitation+"/pdf").header("Authorization",owner))
                .andReturn().getResponse().getStatus());
        assertEquals(1,grants(id));
        assertEquals("PAID",create(owner,draft,key,200).path("status").asText(),
                "The original order remains replayable after the draft was finalized");
        // Recreate the disposable pre-attachment state. Studio attaches the draft and saves its caption in one transaction.
        db.sql("UPDATE invitation_studio_drafts SET status='SUBMITTING',invitation_id=NULL,event_mapping=NULL WHERE id=?")
                .param(draft.id()).update();
        db.sql("DELETE FROM invitation_messages WHERE invitation_id=?").param(invitation).update();
        db.sql("UPDATE invitation_generation_operations SET state='FAILED' WHERE invitation_id=?").param(invitation).update();
        var interrupted = expect(200,get(path),owner);
        assertEquals("FAILED",interrupted.path("fulfillment").asText());
        assertEquals("PAID",interrupted.path("status").asText());
        assertEquals(1,grants(id));
        db.sql("UPDATE invitation_generation_operations SET state='GENERATED' WHERE invitation_id=?").param(invitation).update();
        var recovered = expect(202,post(studio(draft)+"/operation"),owner);
        assertEquals(invitation,recovered.path("invitationId").asLong());
        assertEquals("SUBMITTED",recovered.path("status").asText());
        assertEquals(1,grants(id));
        expect(402,body(post("/api/v1/invitations/"+invitation+"/microsite/publish").header("Idempotency-Key",UUID.randomUUID()),
                Map.of("version",1,"fingerprint","a".repeat(64))),owner);
        expect(402,body(patch("/api/v1/invitations/"+invitation+"/rsvp-settings"),
                Map.of("enabled",true,"maxPartySize",4)),owner);

        String extra = payment+"B";
        gateway.evidence.put(extra,new PaymentGateway.Payment(extra,provider,29900,"INR","captured",0));
        assertTrue(expect(200,callback(path,provider,extra,FakePaymentGateway.KEY_SECRET),owner).path("needsReview").asBoolean());
        gateway.evidence.put(payment,new PaymentGateway.Payment(payment,provider,29900,"INR","failed",0));
        assertEquals("PAID",expect(200,callback(path,provider,payment,FakePaymentGateway.KEY_SECRET),owner).path("status").asText());
        gateway.evidence.put(payment,new PaymentGateway.Payment(payment,provider,29900,"INR","captured",1000));
        expect(200,callback(path,provider,payment,FakePaymentGateway.KEY_SECRET),owner);
        gateway.evidence.put(payment,new PaymentGateway.Payment(payment,provider,29900,"INR","refunded",29900));
        expect(200,callback(path,provider,payment,FakePaymentGateway.KEY_SECRET),owner);
        assertEquals(2,db.sql("SELECT COUNT(*) FROM billing_refund_observations WHERE payment_id=?").param(payment).query(Integer.class).single());
        assertEquals(1,grants(id));
        db.sql("INSERT INTO billing_grants(order_id,capability,expires_at) VALUES (?,'WEBSITE',UTC_TIMESTAMP(6)+INTERVAL 1 DAY)")
                .param(id).update();
        assertTrue(entitlements.publishedWebsitePermitted(invitation));
        db.sql("UPDATE billing_grants SET expires_at=UTC_TIMESTAMP(6)-INTERVAL 1 DAY WHERE order_id=? AND capability='WEBSITE'")
                .param(id).update();
        assertFalse(entitlements.publishedWebsitePermitted(invitation));
        assertEquals(200,mvc.perform(get("/api/v1/invitations/"+invitation+"/pdf").header("Authorization",owner))
                .andReturn().getResponse().getStatus());
    }

    @Test void uncertainCreateAndMissingCallbackRecoverByReceiptWithoutAnotherProviderOrder() throws Exception {
        String owner = customer();
        var first = review(owner);
        String key = UUID.randomUUID().toString();
        int prior = gateway.creations.get();
        gateway.loseNext.set(1);
        var order = create(owner,first,key,200);
        assertEquals("REVIEW_REQUIRED",order.path("status").asText());
        create(owner,first,UUID.randomUUID().toString(),200);
        var different = review(owner);
        create(owner,different,key,409);
        assertEquals(prior+1,gateway.creations.get());
        String id=order.path("id").asText();
        var provider=gateway.findByReceipt(id).getFirst();
        String payment="pay_"+UUID.randomUUID().toString().replace("-","");
        gateway.evidence.put(payment,new PaymentGateway.Payment(payment,provider.id(),29900,"INR","captured",0));
        db.sql("UPDATE billing_orders SET next_check_at=UTC_TIMESTAMP(6) WHERE id=?").param(id).update();
        service.process();
        assertEquals("PAID",expect(200,get("/api/v1/orders/"+id),owner).path("status").asText());
        assertEquals(1,grants(id));
    }

    @Test void providerCurrencyAndAmountMismatchesCannotGrant() throws Exception {
        String owner=customer();
        var draft=review(owner);
        var order=create(owner,draft,UUID.randomUUID().toString(),200);
        String provider=order.path("checkout").path("providerOrder").asText();
        String id=order.path("id").asText();
        String payment="pay_"+id.replace("-","");
        gateway.evidence.put(payment,new PaymentGateway.Payment(payment,provider,1,"USD","captured",0));
        assertEquals("REVIEW_REQUIRED",expect(200,callback("/api/v1/orders/"+id,provider,payment,FakePaymentGateway.KEY_SECRET),owner)
                .path("status").asText());
        assertEquals(0,grants(id));
    }

    @Test void liveAndMisconfiguredCheckoutAreRejectedBySettings() {
        assertThrows(IllegalStateException.class,()->new BillingSettings("live",false,0,0,0,0,0,"","","",""));
        assertThrows(IllegalStateException.class,()->new BillingSettings("test",true,1,29900,79900,149900,30,
                "rzp_live_abc","secret","webhook",""));
        assertThrows(IllegalStateException.class,()->new BillingSettings("test",true,1,0,79900,149900,30,
                "rzp_test_abc","secret","webhook",""));
        assertFalse(new BillingSettings("disabled",false,0,0,0,0,0,"","","","").checkoutEnabled());
    }

    private int grants(String order) {
        return db.sql("SELECT COUNT(*) FROM billing_grants WHERE order_id=?").param(order).query(Integer.class).single();
    }

    private String customer() throws Exception {
        String login=UUID.randomUUID()+"@example.test", password="Synthetic-"+UUID.randomUUID()+"Aa9!";
        String phone="6"+Long.remainderUnsigned(UUID.randomUUID().getLeastSignificantBits(),1_000_000_000_000L)+ "000";
        phone=phone.substring(0,Math.min(phone.length(),15));
        expect(201,body(post("/api/v1/auth/register"),Map.of("login",login,"password",password,"displayName","Test wedding","phoneNumber",phone)),null);
        return "Bearer "+expect(200,body(post("/api/v1/auth/login"),Map.of("login",login,"password",password)),null).path("accessToken").asText();
    }

    private Draft review(String bearer) throws Exception {
        var draft=expect(201,post("/api/v1/studio/drafts"),bearer);
        var payload=(tools.jackson.databind.node.ObjectNode) draft.path("payload");
        payload.put("format","CARD").put("cardTemplate","ROYAL_GOLD").put("bride","Asha")
                .put("groom","Dev").put("date","2099-02-15").put("venue","Palace");
        var id=draft.path("id").asText();
        var result=expect(200,body(put("/api/v1/studio/drafts/"+id),Map.of("revision",0,"step","review","payload",payload)),bearer);
        long revision=result.path("revision").asLong();
        var review=expect(200,body(post("/api/v1/studio/drafts/"+id+"/preview"),Map.of("revision",revision)),bearer);
        return new Draft(id,revision,review.path("fingerprint").asText());
    }

    private JsonNode create(String owner,Draft draft,String key,int status) throws Exception {
        return expect(status,body(post("/api/v1/orders").header("Idempotency-Key",key),
                Map.of("project",draft.id(),"revision",draft.revision(),"packageCode","ESSENTIAL","version",1)),owner);
    }

    private MockHttpServletRequestBuilder callback(String path,String order,String payment,String key) throws Exception {
        return body(post(path+"/verify"), Map.of("razorpay_order_id",order,"razorpay_payment_id",payment,
                "razorpay_signature",sign(key,(order+"|"+payment).getBytes(StandardCharsets.US_ASCII))));
    }

    private byte[] event(String provider,String payment) {
        return json.writeValueAsBytes(Map.of("event","payment.captured",
                "payload",Map.of("payment",Map.of("entity",Map.of("id",payment,"order_id",provider)))));
    }

    private static MockHttpServletRequestBuilder webhook(String id,byte[] raw,String signature) {
        return post("/api/v1/webhooks/razorpay").contentType("application/json").content(raw)
                .header("X-Razorpay-Event-Id",id).header("X-Razorpay-Signature",signature);
    }

    private static String sign(String secret,byte[] bytes) throws Exception {
        var mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(bytes));
    }

    private static String studio(Draft draft) { return "/api/v1/studio/drafts/"+draft.id(); }

    private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request,Object payload) {
        return request.contentType("application/json").content(json.writeValueAsBytes(payload));
    }

    private JsonNode expect(int status,MockHttpServletRequestBuilder request,String bearer) throws Exception {
        if(bearer!=null)request.header("Authorization",bearer);
        var result=mvc.perform(request).andReturn().getResponse();
        assertEquals(status,result.getStatus(),result.getContentAsString());
        return result.getContentAsByteArray().length==0 ? null : json.readTree(result.getContentAsByteArray());
    }
}
