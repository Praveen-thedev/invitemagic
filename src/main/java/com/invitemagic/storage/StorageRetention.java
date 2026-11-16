package com.invitemagic.storage;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.*;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.*;
import java.io.IOException;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Explicit operator API, not a controller/job. All normal invocations are read-only dry runs. */
@Service
public class StorageRetention {
    public record Scan(List<AssetRetentionTransactions.Decision> decisions,String nextCursor){}
    private static final Logger log=LoggerFactory.getLogger(StorageRetention.class);
    private final AssetVersionRepository versions;private final AssetRetentionTransactions transactions;
    private final LocalAssetStore store;private final AssetStorageProperties policy;private final MeterRegistry metrics;
    public StorageRetention(AssetVersionRepository versions,AssetRetentionTransactions transactions,LocalAssetStore store,AssetStorageProperties policy,MeterRegistry metrics){this.versions=versions;this.transactions=transactions;this.store=store;this.policy=policy;this.metrics=metrics;}
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public Scan dryRun(String cursor){
        long start=System.nanoTime();var result=new ArrayList<AssetRetentionTransactions.Decision>();String next=cursor==null?"":cursor;
        for(var version:versions.findByIdGreaterThanOrderByIdAsc(next,PageRequest.of(0,policy.batchSize()))){
            if(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)>=policy.scanMillis())break;
            next=version.getId();result.add(transactions.inspect(next));
        }
        metrics.counter("invitemagic.storage.retention.scanned").increment(result.size());
        return new Scan(List.copyOf(result),next);
    }
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public List<String> apply(List<String> approvedVersions,String approval)throws IOException {
        if(!policy.cleanupEnabled())throw new IllegalStateException("Destructive cleanup is disabled; explicit approved configuration is required");
        if(approval==null||!approval.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,99}"))throw new IllegalArgumentException("A non-sensitive approval/ticket reference is required");
        if(approvedVersions.size()>policy.maxDeletesPerRun())throw new IllegalArgumentException("Deletion batch exceeds configured limit");
        for(String version:approvedVersions)if(!UUID.fromString(version).toString().equals(version))throw new IllegalArgumentException("Invalid version");
        var outcomes=new ArrayList<String>();long start=System.nanoTime();
        // One cooperating worker per root, across JVMs. A second worker fails without touching assets.
        Path guard=store.root().resolve(".maintenance.lock");LocalAssetStore.rejectLinks(guard);
        try(var channel=FileChannel.open(guard,StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
            FileLock lock;try{lock=channel.tryLock();}catch(OverlappingFileLockException busy){throw new IOException("Storage maintenance is already running");}
            if(lock==null)throw new IOException("Storage maintenance is already running");
            try(lock){for(String version:approvedVersions){
                if(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)>=policy.scanMillis())break;
                var claim=transactions.claim(version,approval); // second, durable reference/state/grace check
                if(!claim.candidate()){outcomes.add(claim.reason());metrics.counter("invitemagic.storage.retention.skipped").increment();continue;}
                metrics.counter("invitemagic.storage.retention.attempts").increment();
                try{
                    var deletion=store.deleteVersion(version);
                    transactions.outcome(version,approval,deletion.outcome(),deletion.bytes());outcomes.add(deletion.outcome());
                    metrics.counter("invitemagic.storage.retention.bytes.reclaimed").increment(deletion.bytes());
                    metrics.counter("invitemagic.storage.retention.outcome","result",deletion.outcome()).increment();
                    if(deletion.outcome().equals("DELETE_ERROR"))metrics.counter("invitemagic.storage.retention.errors").increment();
                }catch(IOException e){transactions.outcome(version,approval,"DELETE_ERROR",0);outcomes.add("DELETE_ERROR");metrics.counter("invitemagic.storage.retention.errors").increment();}
                log.info("event=storage_maintenance version={} outcome={}",version,outcomes.getLast());
            }}
        }
        return List.copyOf(outcomes);
    }
}
