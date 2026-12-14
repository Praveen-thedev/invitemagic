package com.invitemagic.billing;

import io.micrometer.core.instrument.MeterRegistry;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import static com.invitemagic.billing.BillingService.problem;

@Service
class BillingRecovery {
    private static final int MAX_ATTEMPTS=16;
    private static final List<String> EVENTS=List.of("payment.authorized","payment.captured","payment.failed",
            "order.paid","refund.processed");
    private record Event(String id,String order,String payment,int tries) {}
    private final PaymentGateway gateway;
    private final BillingService billing;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final JsonMapper json=JsonMapper.builder(JsonFactory.builder().streamReadConstraints(StreamReadConstraints.builder()
            .maxNestingDepth(24).maxStringLength(4096).build()).build())
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    BillingRecovery(ObjectProvider<PaymentGateway> gateways,BillingService billing,JdbcTemplate db,
            PlatformTransactionManager manager,MeterRegistry metrics) {
        this.gateway=gateways.getIfAvailable();
        this.billing=billing;
        this.db=db;
        this.tx=new TransactionTemplate(manager);
        if(gateway!=null) metrics.gauge("invitemagic.billing.oldest.pending.seconds",this,recovery->recovery.oldest());
    }

    void receive(String id,String signature,byte[] body) {
        if(gateway==null) throw problem(HttpStatus.SERVICE_UNAVAILABLE,"Webhook verification is unavailable");
        if(!gateway.webhook(body,signature)) {
            billing.count("webhook_rejected");
            throw problem(HttpStatus.BAD_REQUEST,"Webhook signature is invalid");
        }
        if(id==null || !id.matches("[A-Za-z0-9._-]{1,128}")) throw problem(HttpStatus.BAD_REQUEST,"Webhook event ID is invalid");
        String payment;
        String order;
        try {
            var event=json.readTree(body);
            String type=event.path("event").asString("");
            if(!EVENTS.contains(type)) return;
            var payload=event.path("payload");
            var entity=payload.path("payment").path("entity");
            String idValue=entity.path("id").asString(payload.path("refund").path("entity").path("payment_id").asString(""));
            payment=RazorpayGateway.identifier(idValue,"pay_");
            String orderValue=entity.path("order_id").asString("");
            order=orderValue.isEmpty()?null:RazorpayGateway.identifier(orderValue,"order_");
        } catch(tools.jackson.core.JacksonException | PaymentGateway.Unavailable e) {
            throw problem(HttpStatus.BAD_REQUEST,"Webhook document is invalid");
        }
        String digest=hash(body);
        tx.executeWithoutResult(status->{
            db.update("""
                    INSERT INTO billing_webhook_inbox(provider,event_id,digest,provider_order,payment_id,next_check,created_at)
                    VALUES (?,?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                    ON DUPLICATE KEY UPDATE event_id=billing_webhook_inbox.event_id
                    """,gateway.namespace(),id,digest,order,payment);
            String prior=db.queryForObject("SELECT digest FROM billing_webhook_inbox WHERE provider=? AND event_id=?",
                    String.class,gateway.namespace(),id);
            if(!digest.equals(prior)) throw problem(HttpStatus.CONFLICT,"Webhook event ID was reused");
        });
    }

    @Scheduled(fixedDelay=15000,initialDelay=15000,scheduler="billingScheduler")
    void tick() {
        if(gateway==null) return;
        processInbox();
        reconcileOrders();
    }

    private void processInbox() {
        var events=db.query("""
                SELECT event_id,provider_order,payment_id,tries FROM billing_webhook_inbox
                WHERE provider=? AND next_check<=UTC_TIMESTAMP(6) ORDER BY next_check,event_id LIMIT 5
                """,(rs,i)->new Event(rs.getString(1),rs.getString(2),rs.getString(3),rs.getInt(4)),gateway.namespace());
        for(var event:events) {
            // A worker can stop after persisting its final claim and before scheduling the outcome.
            if(event.tries()>=MAX_ATTEMPTS) {
                db.update("""
                        UPDATE billing_webhook_inbox SET state='REVIEW',next_check=NULL
                        WHERE provider=? AND event_id=? AND tries=? AND next_check<=UTC_TIMESTAMP(6)
                        """,gateway.namespace(),event.id(),event.tries());
                continue;
            }
            int claimed=db.update("""
                    UPDATE billing_webhook_inbox SET tries=tries+1,next_check=TIMESTAMPADD(SECOND,90,UTC_TIMESTAMP(6))
                    WHERE provider=? AND event_id=? AND next_check<=UTC_TIMESTAMP(6) AND tries=?
                    """,gateway.namespace(),event.id(),event.tries());
            if(claimed==0) continue;
            try {
                var payment=gateway.payment(event.payment());
                if(!event.payment().equals(payment.id()) || (event.order()!=null && !event.order().equals(payment.order()))) {
                    complete(event,"REVIEW");
                    continue;
                }
                String id=db.query("SELECT id FROM billing_orders WHERE provider=? AND provider_order=?",
                        (rs,i)->rs.getString(1),gateway.namespace(),payment.order()).stream().findFirst().orElse(null);
                if(id==null) throw new PaymentGateway.Unavailable(); // Provider create may still be reconciling.
                complete(event,billing.apply(id,payment)?"DONE":"REVIEW");
            } catch(PaymentGateway.Unavailable e) {
                int next=event.tries()+1;
                if(next>=MAX_ATTEMPTS) complete(event,"REVIEW");
                else {
                    billing.count("webhook_retry");
                    db.update("""
                            UPDATE billing_webhook_inbox SET next_check=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6))
                            WHERE provider=? AND event_id=? AND tries=?
                            """,backoff(next),gateway.namespace(),event.id(),next);
                }
            }
        }
    }

    private void reconcileOrders() {
        var orders=db.query("""
                SELECT * FROM billing_orders WHERE provider=? AND next_check<=UTC_TIMESTAMP(6)
                ORDER BY next_check,id LIMIT 5
                """,BillingService::row,gateway.namespace());
        for(var order:orders) {
            if(order.polls()>=MAX_ATTEMPTS) {
                db.update("""
                        UPDATE billing_orders SET state='REVIEW_REQUIRED',next_check=NULL,
                            review_reason=COALESCE(review_reason,'CHECKS_EXHAUSTED')
                        WHERE id=? AND polls=? AND next_check<=UTC_TIMESTAMP(6) AND state<>'PAID'
                        """,order.id(),order.polls());
                continue;
            }
            int claimed=db.update("""
                    UPDATE billing_orders SET polls=polls+1,next_check=TIMESTAMPADD(SECOND,120,UTC_TIMESTAMP(6))
                    WHERE id=? AND polls=? AND next_check<=UTC_TIMESTAMP(6)
                    """,order.id(),order.polls());
            if(claimed==0) continue;
            try {
                if(order.external()==null) {
                    var found=gateway.byReceipt(order.id());
                    if(found.size()>1) {
                        billing.review(order.id(),"MULTIPLE_ORDERS",true);
                        continue;
                    }
                    if(found.size()==1) {
                        billing.bind(order,found.getFirst());
                        continue;
                    }
                } else {
                    var found=gateway.payments(order.external());
                    for(var payment:found) billing.apply(order.id(),payment);
                }
            } catch(PaymentGateway.Unavailable e) { billing.count("reconcile_retry"); }
            int next=order.polls()+1;
            if(next>=MAX_ATTEMPTS) {
                db.update("""
                        UPDATE billing_orders SET state='REVIEW_REQUIRED',next_check=NULL,
                            review_reason=COALESCE(review_reason,'CHECKS_EXHAUSTED')
                        WHERE id=? AND polls=? AND next_check IS NOT NULL AND state<>'PAID'
                        """,order.id(),next);
            } else {
                db.update("""
                        UPDATE billing_orders SET next_check=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6)) WHERE id=? AND polls=?
                        AND next_check IS NOT NULL AND state<>'PAID'
                        """,backoff(next),order.id(),next);
            }
        }
    }

    private void complete(Event event,String state) {
        db.update("UPDATE billing_webhook_inbox SET state=?,next_check=NULL WHERE provider=? AND event_id=? AND tries=?",
                state,gateway.namespace(),event.id(),event.tries()+1);
        billing.count(state.equals("DONE")?"webhook_processed":"webhook_review");
    }

    private static int backoff(int tries) { return Math.min(3600,30*(1<<Math.min(tries,7))); }
    private double oldest() {
        return db.queryForObject("""
                SELECT COALESCE(TIMESTAMPDIFF(SECOND,MIN(created_at),UTC_TIMESTAMP(6)),0)
                FROM billing_orders WHERE provider=? AND state IN ('CREATED','CHECKOUT_READY','PENDING','REVIEW_REQUIRED')
                """,Double.class,gateway.namespace());
    }
    private static String hash(byte[] data) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException("Webhook digest algorithm unavailable"); }
    }
}

