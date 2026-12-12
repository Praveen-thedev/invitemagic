package com.invitemagic.billing;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.auth.AuthService;
import com.invitemagic.auth.dto.LoginRequest;
import com.invitemagic.auth.dto.RegisterRequest;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static com.invitemagic.billing.FakePaymentGateway.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties={"app.billing.mode=DISABLED","app.billing.checkout-enabled=true","app.billing.required=true",
        "app.billing.plans[0].code=ESSENTIAL","app.billing.plans[0].version=4","app.billing.plans[0].amount=23333",
        "app.billing.plans[1].code=ROYAL","app.billing.plans[1].version=4","app.billing.plans[1].amount=55555",
        "app.billing.plans[1].hosting-days=90"})
@ContextConfiguration(initializers=AuthTestInitializer.class)
@Import(BillingFixture.class)
class BillingIntegrationTests {
    private static final String STUDIO="/api/v1/studio/drafts";
    private static final String ORDERS="/api/v1/orders";
    private record Draft(String id,String hash,long revision) {}
    @Autowired AuthService auth;
    @Autowired WebApplicationContext context;
    @Autowired JsonMapper json;
    @Autowired FakePaymentGateway gateway;
    @Autowired BillingRecovery recovery;
    @Autowired JdbcTemplate db;
    MockMvc mvc;

    @BeforeEach void setup() {
        mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        gateway.loseCreateResponse=false;
        gateway.unavailable=false;
    }

    @Test void orderOwnershipStrictPricingAndConcurrentClicks() throws Exception {
        var owner=actor();
        var stranger=actor();
        var draft=draft(owner);
        var localized=call(get("/api/v1/packages").header("Accept-Language","hi"),null,null,200);
        assertEquals("एसेंशियल",localized.path("packages").get(0).path("name").asString());
        assertEquals(23333,localized.path("packages").get(0).path("amount").asLong());
        var forged=Map.of("draft",draft.id(),"revision",draft.revision(),"fingerprint",draft.hash(),
                "packageCode","ESSENTIAL","packageVersion",4,"amount",1);
        call(post(ORDERS).header("Idempotency-Key",UUID.randomUUID()),owner,forged,400);
        call(post(ORDERS).header("Idempotency-Key",UUID.randomUUID()),stranger,body(draft,4),404);
        call(post(ORDERS).header("Idempotency-Key",UUID.randomUUID()),owner,body(draft,3),409);
        call(post(STUDIO+"/"+draft.id()+"/finalize").header("Idempotency-Key",UUID.randomUUID()),owner,
                Map.of("revision",draft.revision(),"fingerprint",draft.hash()),402);
        int before=gateway.calls.get();
        UUID key=UUID.randomUUID();
        try(var executor=Executors.newFixedThreadPool(2)) {
            var a=executor.submit((Callable<JsonNode>)()->reserve(owner,draft,key));
            var b=executor.submit((Callable<JsonNode>)()->reserve(owner,draft,UUID.randomUUID()));
            assertEquals(a.get(15,TimeUnit.SECONDS).path("id"),b.get(15,TimeUnit.SECONDS).path("id"));
        }
        var result=reserve(owner,draft,key);
        assertEquals(before+1,gateway.calls.get());
        assertEquals(23333,result.path("amount").asLong());
        assertEquals("INR",result.path("currency").asString());
        var id=result.path("id").asString();
        call(get(ORDERS+"/"+id),stranger,null,404);
        call(get(ORDERS+"/"+id),null,null,401);
        assertEquals(0,call(get(ORDERS),stranger,null,200).path("orders").size());
        call(post(ORDERS).header("Idempotency-Key",key),owner,body(draft(owner),4),409);
    }

    @Test void authoritativeEvidenceWebhookRaceRefundsAndPaidGeneration() throws Exception {
        var owner=actor();
        var project=draft(owner);
        var order=reserve(owner,project,UUID.randomUUID());
        String id=order.path("id").asString(), external=order.path("checkout").path("providerOrder").asString();
        String payment="pay_"+UUID.randomUUID().toString().replace("-","");
        call(post(ORDERS+"/"+id+"/verify"),owner,Map.of("paymentId",payment,"signature","0".repeat(64)),400);
        String signature=callbackSignature(external,payment);
        var callback=Map.of("paymentId",payment,"signature",signature);
        gateway.ledger.put(payment,new PaymentGateway.Payment(payment,"order_unrelated",23333,"INR","authorized",0,false));
        call(post(ORDERS+"/"+id+"/verify"),owner,callback,409);
        gateway.ledger.put(payment,new PaymentGateway.Payment(payment,external,23333,"USD","authorized",0,false));
        call(post(ORDERS+"/"+id+"/verify"),owner,callback,409);
        gateway.ledger.put(payment,new PaymentGateway.Payment(payment,external,23332,"INR","authorized",0,false));
        call(post(ORDERS+"/"+id+"/verify"),owner,callback,409);
        gateway.ledger.put(payment,new PaymentGateway.Payment(payment,external,23333,"INR","authorized",0,false));
        assertNotEquals("PAID",call(post(ORDERS+"/"+id+"/verify"),owner,callback,200).path("state").asString());
        String event="evt_"+UUID.randomUUID();
        String payload="{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\""+payment+"\",\"order_id\":\""+external+"\"}}}}";
        webhook(event,payload,"0".repeat(64),400);
        String webhookSignature=signature(WEBHOOK_SECRET,payload.getBytes(StandardCharsets.UTF_8));
        webhook(event,payload,webhookSignature,204);
        webhook(event,payload,webhookSignature,204);
        webhook(event,payload+" ",signature(WEBHOOK_SECRET,(payload+" ").getBytes(StandardCharsets.UTF_8)),409);
        gateway.ledger.put(payment,new PaymentGateway.Payment(payment,external,23333,"INR","captured",0,true));
        try(var executor=Executors.newFixedThreadPool(2)) {
            var a=executor.submit(()->recovery.tick());
            var b=executor.submit((Callable<JsonNode>)()->call(post(ORDERS+"/"+id+"/verify"),owner,callback,200));
            a.get(15,TimeUnit.SECONDS);
            assertEquals("PAID",b.get(15,TimeUnit.SECONDS).path("state").asString());
        }
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM billing_grants WHERE order_id=?",Integer.class,id));
        gateway.ledger.put(payment,new PaymentGateway.Payment(payment,external,23333,"INR","failed",0,false));
        assertEquals("PAID",call(post(ORDERS+"/"+id+"/verify"),owner,callback,200).path("state").asString());
        String duplicate="pay_duplicate"+UUID.randomUUID().toString().replace("-","");
        gateway.ledger.put(duplicate,new PaymentGateway.Payment(duplicate,external,23333,"INR","captured",0,true));
        assertTrue(call(post(ORDERS+"/"+id+"/verify"),owner,
                Map.of("paymentId",duplicate,"signature",callbackSignature(external,duplicate)),200).path("needsReview").asBoolean());
        for(long total:new long[]{4000,23333}) {
            gateway.ledger.put(payment,new PaymentGateway.Payment(payment,external,23333,"INR",
                    total==23333?"refunded":"captured",total,true));
            assertEquals("PAID",call(post(ORDERS+"/"+id+"/verify"),owner,callback,200).path("state").asString());
        }
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM billing_refund_observations WHERE payment_id=?",Integer.class,payment));
        var generated=call(post(STUDIO+"/"+project.id()+"/finalize").header("Idempotency-Key",UUID.randomUUID()),owner,
                Map.of("revision",project.revision(),"fingerprint",project.hash()),202);
        long invitation=generated.path("invitationId").asLong();
        assertTrue(invitation>0);
        call(get("/api/v1/invitations/"+invitation+"/image"),owner,null,200);
        call(post("/api/v1/invitations/"+invitation+"/cinematic/videos").header("Idempotency-Key",UUID.randomUUID()),
                owner,Map.of("options",Map.of("templateCode","ROYAL_PALACE_01","templateVersion",1,"locale","en",
                        "includeHashtag",false),"snapshotFingerprint","a".repeat(64)),402);
        call(post("/api/v1/invitations/"+invitation+"/microsite/publish").header("Idempotency-Key",UUID.randomUUID()),
                owner,Map.of("version",1,"fingerprint","a".repeat(64)),402);
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM billing_orders WHERE draft_id=?",Integer.class,project.id()));
        // Exercise the same grant expiry predicate for an invitation independently of the renderer.
        db.update("INSERT INTO billing_grants(order_id,capability,expires_at) VALUES (?,'WEBSITE',TIMESTAMPADD(DAY,1,UTC_TIMESTAMP(6)))",id);
        assertTrue(call(get(STUDIO+"/"+project.id()+"/entitlements"),owner,null,200).path("capabilities").toString().contains("WEBSITE"));
        db.update("UPDATE billing_grants SET expires_at=TIMESTAMPADD(DAY,-1,UTC_TIMESTAMP(6)) WHERE order_id=? AND capability='WEBSITE'",id);
        assertFalse(call(get(STUDIO+"/"+project.id()+"/entitlements"),owner,null,200).path("capabilities").toString().contains("WEBSITE"));
        call(get("/api/v1/invitations/"+invitation+"/pdf"),owner,null,200);
    }

    @Test void lostCreateResponseAndLostCallbackRecoverOneOrder() throws Exception {
        String owner=actor();
        var project=draft(owner);
        gateway.loseCreateResponse=true;
        int before=gateway.calls.get();
        var uncertain=reserve(owner,project,UUID.randomUUID());
        String id=uncertain.path("id").asString();
        assertEquals("REVIEW_REQUIRED",uncertain.path("state").asString());
        assertEquals(id,reserve(owner,project,UUID.randomUUID()).path("id").asString());
        assertEquals(before+1,gateway.calls.get());
        due(id);
        recovery.tick();
        var ready=call(get(ORDERS+"/"+id),owner,null,200).path("order");
        assertEquals("CHECKOUT_READY",ready.path("state").asString());
        String order=ready.path("checkout").path("providerOrder").asString();
        String payment="pay_recovered"+UUID.randomUUID().toString().replace("-","");
        gateway.ledger.put(payment,new PaymentGateway.Payment(payment,order,23333,"INR","captured",0,true));
        gateway.unavailable=true;
        due(id);
        recovery.tick();
        assertNotEquals("PAID",call(get(ORDERS+"/"+id),owner,null,200).path("order").path("state").asString());
        gateway.unavailable=false;
        due(id);
        recovery.tick();
        assertEquals("PAID",call(get(ORDERS+"/"+id),owner,null,200).path("order").path("state").asString());
    }

    private void due(String id) { db.update("UPDATE billing_orders SET next_check=UTC_TIMESTAMP(6) WHERE id=?",id); }
    private JsonNode reserve(String owner,Draft draft,UUID key) throws Exception {
        return call(post(ORDERS).header("Idempotency-Key",key),owner,body(draft,4),200);
    }
    private Map<String,Object> body(Draft draft,int version) {
        return Map.of("draft",draft.id(),"revision",draft.revision(),"fingerprint",draft.hash(),"packageCode","ESSENTIAL","packageVersion",version);
    }
    private Draft draft(String owner) throws Exception {
        String id=call(post(STUDIO),owner,null,201).path("id").asString();
        var card=new java.util.LinkedHashMap<String,Object>();
        card.put("format","CARD");card.put("cardTemplate","ROYAL_GOLD");card.put("bride","Anaya");
        card.put("groom","Kabir");card.put("date","2099-02-15");card.put("venue","Garden");
        card.put("cardLanguage","en");card.put("sceneLanguage","en");card.put("captionLanguage","en");
        card.put("events",java.util.List.of());card.put("tone","SIMPLE");card.put("includeHashtag",false);
        long revision=call(put(STUDIO+"/"+id),owner,Map.of("revision",0,"step","review","payload",card),200).path("revision").asLong();
        String hash=call(post(STUDIO+"/"+id+"/preview"),owner,Map.of("revision",revision),200).path("fingerprint").asString();
        return new Draft(id,hash,revision);
    }
    private String actor() {
        var email=UUID.randomUUID()+"@billing.example.test";
        var password=UUID.randomUUID()+"Aa9!";
        String phone="4"+String.format("%014d",new java.security.SecureRandom().nextLong(100000000000000L));
        auth.register(new RegisterRequest(email,password,"Synthetic billing customer",phone));
        return "Bearer "+auth.login(new LoginRequest(email,password)).accessToken();
    }
    private void webhook(String id,String raw,String signature,int wanted) throws Exception {
        var result=mvc.perform(post("/api/v1/webhooks/razorpay").contentType("application/json")
                .header("X-Razorpay-Event-Id",id).header("X-Razorpay-Signature",signature).content(raw)).andReturn().getResponse();
        assertEquals(wanted,result.getStatus(),()->new String(result.getContentAsByteArray(),StandardCharsets.UTF_8));
    }
    private JsonNode call(MockHttpServletRequestBuilder request,String owner,Object body,int wanted) throws Exception {
        if(owner!=null) request.header("Authorization",owner);
        if(body!=null) request.contentType("application/json").content(json.writeValueAsBytes(body));
        var result=mvc.perform(request).andReturn().getResponse();
        assertEquals(wanted,result.getStatus(),()->new String(result.getContentAsByteArray(),StandardCharsets.UTF_8));
        return result.getContentType()!=null && result.getContentType().contains("json")?json.readTree(result.getContentAsByteArray()):null;
    }
}

