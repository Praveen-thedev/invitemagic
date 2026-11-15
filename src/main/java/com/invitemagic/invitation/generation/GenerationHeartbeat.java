package com.invitemagic.invitation.generation;

import jakarta.annotation.PreDestroy;
import org.slf4j.*;
import org.springframework.stereotype.Component;
import java.util.concurrent.*;

/** One small scheduler renews only admitted renders; it never queues rendering jobs. */
@Component
public class GenerationHeartbeat {
    private static final Logger log=LoggerFactory.getLogger(GenerationHeartbeat.class);
    private final ScheduledThreadPoolExecutor timer=new ScheduledThreadPoolExecutor(1,r->{var t=new Thread(r,"generation-lease"); t.setDaemon(true); return t;});
    private final GenerationTransactions transactions;
    private final GenerationProperties policy;
    public GenerationHeartbeat(GenerationTransactions transactions,GenerationProperties policy) {
        this.transactions=transactions; this.policy=policy; timer.setRemoveOnCancelPolicy(true);
    }
    public AutoCloseable track(Long customer,GenerationTransactions.Snapshot claim) {
        int interval=Math.max(1,policy.leaseSeconds()/3);
        var future=timer.scheduleAtFixedRate(()->{
            try { transactions.heartbeat(customer,claim); }
            catch (RuntimeException e) { log.warn("event=generation_lease_renewal_failed operationId={}",claim.operationId()); }
        },interval,interval,TimeUnit.SECONDS);
        return ()->future.cancel(false);
    }
    @PreDestroy void close() { timer.shutdownNow(); }
}
