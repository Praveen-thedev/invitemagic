package com.invitemagic.billing;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.auth.CustomerMessages;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static com.invitemagic.billing.BillingSettings.Capability;

@Service
public class BillingService {
    public record PackageView(String code,int version,Long amount,String currency,int hostingDays,List<Capability> capabilities,boolean manual,
            String name,String description) {}
    public record Catalog(boolean checkoutAvailable,List<PackageView> packages) {}
    public record Checkout(String key,String providerOrder,long amount,String currency) {}
    public record Receipt(String id,String draft,String packageCode,int packageVersion,long amount,String currency,int hostingDays,
            String state,boolean needsReview,String fulfillment,Long invitationId,Instant createdAt,Instant paidAt,Checkout checkout) {}
    public record Attempt(String reference,String state,long refundedMinor) {}
    public record Detail(Receipt order,List<Attempt> attempts) {}
    public record History(List<Receipt> orders,boolean hasMore) {}
    record Order(String id,String draft,long owner,String provider,String external,String code,int version,long amount,
            int mask,int hosting,String state,String review,String settled,int polls,Instant created,Instant paid) {}
    private record Reservation(Order order,boolean created) {}
    private record Project(String status,String hash,long revision,boolean required,Long invitation) {}

    private final JdbcTemplate db;
    private final CurrentCustomer current;
    private final BillingSettings settings;
    private final PaymentGateway gateway;
    private final TransactionTemplate tx;
    private final MeterRegistry metrics;

    BillingService(JdbcTemplate db,CurrentCustomer current,BillingSettings settings,ObjectProvider<PaymentGateway> gateways,
            PlatformTransactionManager transactionManager,MeterRegistry metrics) {
        this.db=db;
        this.current=current;
        this.settings=settings;
        this.gateway=gateways.getIfAvailable();
        this.tx=new TransactionTemplate(transactionManager);
        this.metrics=metrics;
    }

    public Catalog packages() {
        var plans=new java.util.ArrayList<>(settings.plans().stream().map(p->
                packageView(p.code(),p.version(),p.amount(),p.hostingDays(),p.capabilities(),false)).toList());
        if(!plans.isEmpty()) plans.add(packageView("BESPOKE",1,null,0,List.of(),true));
        return new Catalog(open(),List.copyOf(plans));
    }

    private static PackageView packageView(String code,int version,Long amount,int hostingDays,List<Capability> capabilities,boolean manual) {
        return new PackageView(code,version,amount,"INR",hostingDays,capabilities,manual,
                CustomerMessages.billingPlan(code,"name"),CustomerMessages.billingPlan(code,"description"));
    }

    public Receipt start(UUID draft,UUID key,String code,int version,long revision,String hash,Set<Capability> requirements) {
        long owner=current.customerId();
        var reservation=tx.execute(status->{
            db.queryForObject("SELECT id FROM customers WHERE id=? FOR UPDATE",Long.class,owner);
            var project=project(draft.toString(),owner,true);
            var replay=db.query("""
                    SELECT o.* FROM billing_order_keys k JOIN billing_orders o ON o.id=k.order_id
                    WHERE k.customer_id=? AND k.request_key=?
                    """,BillingService::row,owner,key.toString()).stream().findFirst();
            if(replay.isPresent()) {
                var prior=replay.get();
                if(!prior.draft().equals(draft.toString()) || !prior.code().equals(code) || prior.version()!=version)
                    throw problem(HttpStatus.CONFLICT,"Checkout key was used for another purchase");
                String priorHash=db.queryForObject("SELECT request_fingerprint FROM billing_order_keys WHERE customer_id=? AND request_key=?",
                        String.class,owner,key.toString());
                if(!hash.equals(priorHash)) throw problem(HttpStatus.CONFLICT,"Checkout key was used for another purchase");
                return new Reservation(prior,false);
            }
            var existing=forDraft(draft.toString(),owner);
            if(existing!=null) {
                if(!existing.code().equals(code) || existing.version()!=version)
                    throw problem(HttpStatus.CONFLICT,"This project already has a package order");
                attachKey(owner,key,existing.id(),hash);
                return new Reservation(existing,false);
            }
            if(!open()) throw problem(HttpStatus.SERVICE_UNAVAILABLE,"Test checkout is unavailable");
            if(!project.required() || !"DRAFT".equals(project.status()) || project.revision()!=revision
                    || !hash.equals(project.hash())) throw problem(HttpStatus.CONFLICT,"Review this draft before checkout");
            var plan=settings.plans().stream().filter(p->p.code().equals(code) && p.version()==version).findFirst()
                    .orElseThrow(()->problem(HttpStatus.CONFLICT,"Package changed; refresh pricing"));
            if(!plan.capabilities().containsAll(requirements))
                throw problem(HttpStatus.PAYMENT_REQUIRED,"This package does not cover your draft");
            String id=UUID.randomUUID().toString();
            db.update("""
                    INSERT INTO billing_orders(id,draft_id,customer_id,provider,package_code,package_version,amount,currency,
                        benefits,hosting_days,state,next_check,created_at)
                    VALUES (?,?,?,?,?,?,?,'INR',?,?,'CREATED',TIMESTAMPADD(SECOND,60,UTC_TIMESTAMP(6)),UTC_TIMESTAMP(6))
                    """,id,draft.toString(),owner,gateway.namespace(),code,version,plan.amount(),plan.mask(),plan.hostingDays());
            attachKey(owner,key,id,hash);
            return new Reservation(order(id,false),true);
        });
        var order=reservation.order();
        if(reservation.created()) {
            count("checkout_reserved");
            try { bind(order,gateway.create(order.id(),order.amount())); }
            catch(PaymentGateway.Unavailable e) { review(order.id(),"ORDER_UNCERTAIN",false); }
        }
        return receipt(order(order.id(),false));
    }

    public Receipt draftOrder(UUID draft) {
        long owner=current.customerId();
        project(draft.toString(),owner,false);
        var order=forDraft(draft.toString(),owner);
        return order==null?null:receipt(order);
    }

    public Detail detail(UUID id) {
        var order=owned(id);
        return new Detail(receipt(order),db.query("""
                SELECT payment_id,state,amount_refunded FROM billing_attempts WHERE order_id=?
                ORDER BY updated_at DESC,payment_id LIMIT 100
                """,(rs,i)->new Attempt(rs.getString(1),rs.getString(2),rs.getLong(3)),order.id()));
    }

    public History history(int page) {
        if(page<0 || page>1000) throw problem(HttpStatus.BAD_REQUEST,"Invalid order page");
        var rows=db.query("""
                SELECT * FROM billing_orders WHERE customer_id=? ORDER BY created_at DESC,id DESC LIMIT 21 OFFSET ?
                """,BillingService::row,current.customerId(),page*20);
        return new History(rows.stream().limit(20).map(this::receipt).toList(),rows.size()>20);
    }

    public Receipt verify(UUID id,String payment,String signature) {
        var order=owned(id);
        if(!availableFor(order) || order.external()==null)
            throw problem(HttpStatus.SERVICE_UNAVAILABLE,"Payment verification is unavailable");
        if(!gateway.callback(order.external(),payment,signature)) {
            count("callback_rejected");
            throw problem(HttpStatus.BAD_REQUEST,"Payment signature is invalid");
        }
        try {
            var evidence=gateway.payment(payment);
            if(!payment.equals(evidence.id())) throw new PaymentGateway.Unavailable();
            if(!apply(order.id(),evidence))
                throw problem(HttpStatus.CONFLICT,"Payment does not match this order");
        } catch(PaymentGateway.Unavailable e) {
            pending(order.id());
        }
        return receipt(order(order.id(),false));
    }

    void bind(Order reserved,PaymentGateway.Order provider) {
        if(!reserved.id().equals(provider.receipt()) || provider.amount()!=reserved.amount() || !"INR".equals(provider.currency())) {
            review(reserved.id(),"ORDER_MISMATCH",true);
            return;
        }
        tx.executeWithoutResult(status->{
            var order=order(reserved.id(),true);
            if(order.external()==null) {
                db.update("""
                        UPDATE billing_orders SET provider_order=?,state='CHECKOUT_READY',review_reason=NULL,
                            polls=0,next_check=TIMESTAMPADD(SECOND,30,UTC_TIMESTAMP(6)) WHERE id=?
                        """,provider.id(),order.id());
            } else if(!order.external().equals(provider.id())) {
                review(order.id(),"MULTIPLE_ORDERS",true);
            }
        });
    }

    boolean apply(String id,PaymentGateway.Payment evidence) {
        return Boolean.TRUE.equals(tx.execute(status->{
            var target=order(id,false);
            var project=project(target.draft(),target.owner(),true);
            var order=order(id,true);
            if(!evidence.order().equals(order.external()) || evidence.amount()!=order.amount()
                    || !"INR".equals(evidence.currency()) || evidence.refunded()<0 || evidence.refunded()>order.amount()) {
                review(id,"PAYMENT_MISMATCH",false);
                count("evidence_mismatch");
                return false;
            }
            String observed=switch(evidence.state()) {
                case "captured","refunded" -> evidence.captured() || (evidence.state().equals("refunded") && evidence.refunded()==order.amount())
                        ? "CAPTURED" : null;
                case "authorized" -> !evidence.captured() && evidence.refunded()==0 ? "AUTHORIZED" : null;
                case "failed" -> !evidence.captured() && evidence.refunded()==0 ? "FAILED" : null;
                case "created" -> !evidence.captured() && evidence.refunded()==0 ? "CREATED" : null;
                default -> null;
            };
            if(observed==null) {
                review(id,"PAYMENT_MISMATCH",false);
                return false;
            }
            db.update("""
                    INSERT INTO billing_attempts(provider,payment_id,order_id,state,updated_at)
                    VALUES (?,?,?,?,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE payment_id=billing_attempts.payment_id
                    """,order.provider(),evidence.id(),id,observed);
            var saved=db.queryForMap("""
                    SELECT order_id,state,amount_refunded FROM billing_attempts WHERE provider=? AND payment_id=? FOR UPDATE
                    """,order.provider(),evidence.id());
            if(!id.equals(saved.get("order_id"))) {
                review(id,"PAYMENT_MISMATCH",false);
                return false;
            }
            long refunded=Math.max(((Number)saved.get("amount_refunded")).longValue(),evidence.refunded());
            String prior=(String)saved.get("state");
            String next=rank(prior)>rank(observed)?prior:observed;
            if(refunded==order.amount()) next="REFUNDED";
            if(!next.equals(prior) || refunded!=((Number)saved.get("amount_refunded")).longValue()) {
                db.update("""
                        UPDATE billing_attempts SET state=?,amount_refunded=?,updated_at=UTC_TIMESTAMP(6)
                        WHERE provider=? AND payment_id=?
                        """,next,refunded,order.provider(),evidence.id());
            }
            if(refunded>0) db.update("""
                    INSERT INTO billing_refund_observations(provider,payment_id,amount_refunded,observed_at)
                    VALUES (?,?,?,UTC_TIMESTAMP(6))
                    ON DUPLICATE KEY UPDATE amount_refunded=billing_refund_observations.amount_refunded
                    """,order.provider(),evidence.id(),refunded);
            if(!"CAPTURED".equals(next) && !"REFUNDED".equals(next)) {
                if("AUTHORIZED".equals(next)) pending(id);
                return true;
            }
            if(order.settled()!=null && !order.settled().equals(evidence.id())) {
                review(id,"DUPLICATE_CAPTURE",false);
                count("duplicate_capture");
                return true;
            }
            if(refunded>0) review(id,"REFUND_OBSERVED",false);
            if(order.settled()!=null || "REFUNDED".equals(next)) return true;
            if("DISCARDED".equals(project.status())) {
                review(id,"DISCARDED_PROJECT",true);
                return true;
            }
            db.update("""
                    UPDATE billing_orders SET state='PAID',settled_payment=?,paid_at=UTC_TIMESTAMP(6),next_check=NULL,
                        review_reason=CASE WHEN ?=0 THEN NULL ELSE review_reason END WHERE id=?
                    """,evidence.id(),refunded,id);
            for(var capability:Capability.values()) {
                if((order.mask()&capability.bit)==0) continue;
                Integer days=capability==Capability.WEBSITE || capability==Capability.RSVP?order.hosting():null;
                db.update("INSERT INTO billing_grants(order_id,capability,expires_at) VALUES (?,?,TIMESTAMPADD(DAY,?,UTC_TIMESTAMP(6)))",
                        id,capability.name(),days);
            }
            count("capture_fulfilled");
            return true;
        }));
    }

    private static int rank(String state) {
        return switch(state) { case "AUTHORIZED" -> 2; case "CAPTURED" -> 3; case "REFUNDED" -> 4; default -> 1; };
    }

    void pending(String id) {
        db.update("""
                UPDATE billing_orders SET state=CASE WHEN state='CHECKOUT_READY' THEN 'PENDING' ELSE state END,
                  next_check=CASE WHEN next_check IS NULL AND polls<16 THEN TIMESTAMPADD(SECOND,30,UTC_TIMESTAMP(6))
                    ELSE next_check END WHERE id=? AND state IN ('CHECKOUT_READY','PENDING')
                """,id);
    }

    void review(String id,String reason,boolean stopPolling) {
        db.update("""
                UPDATE billing_orders SET state=CASE WHEN state='PAID' THEN state ELSE 'REVIEW_REQUIRED' END,
                    review_reason=?,next_check=CASE WHEN ? THEN NULL ELSE next_check END WHERE id=?
                """,reason,stopPolling,id);
        count("review");
    }

    Order order(String id,boolean lock) {
        return db.query("SELECT * FROM billing_orders WHERE id=?"+(lock?" FOR UPDATE":""),BillingService::row,id)
                .stream().findFirst().orElseThrow(BillingService::notFound);
    }
    private Order owned(UUID id) {
        return db.query("SELECT * FROM billing_orders WHERE id=? AND customer_id=?",BillingService::row,id.toString(),current.customerId())
                .stream().findFirst().orElseThrow(BillingService::notFound);
    }
    private Order forDraft(String id,long owner) {
        return db.query("SELECT * FROM billing_orders WHERE draft_id=? AND customer_id=?",BillingService::row,id,owner)
                .stream().findFirst().orElse(null);
    }
    private Project project(String id,long owner,boolean lock) {
        return db.query("""
                SELECT status,preview_hash,revision,billing_required,invitation_id FROM invitation_studio_drafts
                WHERE id=? AND customer_id=?
                """+(lock?" FOR UPDATE":""),(rs,i)->new Project(rs.getString(1),rs.getString(2),rs.getLong(3),rs.getBoolean(4),
                rs.getObject(5,Long.class)),id,owner).stream().findFirst().orElseThrow(BillingService::notFound);
    }
    private void attachKey(long owner,UUID key,String id,String hash) {
        db.update("INSERT INTO billing_order_keys(customer_id,request_key,order_id,request_fingerprint) VALUES (?,?,?,?)",
                owner,key.toString(),id,hash);
    }
    boolean availableFor(Order order) { return gateway!=null && gateway.namespace().equals(order.provider()); }
    private boolean open() { return settings.checkoutEnabled() && gateway!=null; }
    private Receipt receipt(Order order) {
        var project=project(order.draft(),order.owner(),false);
        Checkout checkout=open() && availableFor(order) && project.status().equals("DRAFT") && order.external()!=null
                && List.of("CHECKOUT_READY","PENDING").contains(order.state())
                ? new Checkout(gateway.publicKey(),order.external(),order.amount(),"INR") : null;
        return new Receipt(order.id(),order.draft(),order.code(),order.version(),order.amount(),"INR",order.hosting(),
                order.state(),order.review()!=null,project.status(),project.invitation(),order.created(),order.paid(),checkout);
    }
    void count(String event) { metrics.counter("invitemagic.billing.events","event",event).increment(); }
    static Order row(ResultSet rs,int index) throws SQLException {
        var paid=rs.getTimestamp("paid_at");
        return new Order(rs.getString("id"),rs.getString("draft_id"),rs.getLong("customer_id"),rs.getString("provider"),
                rs.getString("provider_order"),rs.getString("package_code"),rs.getInt("package_version"),rs.getLong("amount"),
                rs.getInt("benefits"),rs.getInt("hosting_days"),rs.getString("state"),rs.getString("review_reason"),rs.getString("settled_payment"),
                rs.getInt("polls"),rs.getTimestamp("created_at").toInstant(),paid==null?null:paid.toInstant());
    }
    static ResponseStatusException problem(HttpStatus status,String reason) { return new ResponseStatusException(status,reason); }
    static ResponseStatusException notFound() { return problem(HttpStatus.NOT_FOUND,"Order or wedding project was not found"); }
}

