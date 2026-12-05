package com.invitemagic.cinematic;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import static com.invitemagic.cinematic.VideoDtos.*;

@Component
final class VideoWorker implements SmartLifecycle {
    private static final Logger LOG=LoggerFactory.getLogger(VideoWorker.class);
    private final String owner=UUID.randomUUID().toString();
    private final VideoTools tools;
    private final VideoProperties limits;
    private final VideoLeases leases;
    private final VideoSnapshotCodec codec;
    private final VideoEncoder encoder;
    private final VideoDisk disk;
    private final MeterRegistry metrics;
    private final AtomicBoolean busy=new AtomicBoolean();
    private final AtomicBoolean running=new AtomicBoolean();
    private ScheduledExecutorService worker;
    private ScheduledExecutorService heartbeats;
    private long lastCleanup=System.nanoTime();

    VideoWorker(VideoTools tools,VideoProperties limits,VideoLeases leases,VideoSnapshotCodec codec,
            VideoEncoder encoder,VideoDisk disk,MeterRegistry metrics,VideoJobStore jobs) {
        this.tools=tools;this.limits=limits;this.leases=leases;this.codec=codec;this.encoder=encoder;this.disk=disk;this.metrics=metrics;
        metrics.gauge("invitemagic.video.worker.active",busy,flag->flag.get()?1:0);
        metrics.gauge("invitemagic.video.available",tools,value->value.available()?1:0);
        metrics.gauge("invitemagic.video.queued",jobs,VideoJobStore::queued);
        metrics.gauge("invitemagic.video.queue.oldest.seconds",jobs,VideoJobStore::oldestQueuedSeconds);
    }

    @Override public boolean isAutoStartup() { return tools.available(); }
    @Override public boolean isRunning() { return running.get(); }
    @Override public int getPhase() { return Integer.MAX_VALUE-100; }

    @Override public synchronized void start() {
        if(!tools.available() || !running.compareAndSet(false,true)) return;
        worker=Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("video-queue").factory());
        heartbeats=Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("video-heartbeat").factory());
        worker.scheduleWithFixedDelay(this::poll,0,1,TimeUnit.SECONDS);
    }

    @Override public synchronized void stop() {
        if(!running.compareAndSet(true,false)) return;
        worker.shutdownNow();
        try { worker.awaitTermination(8,TimeUnit.SECONDS); }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); }
        finally { heartbeats.shutdownNow(); }
    }

    private void poll() {
        if(!running.get()) return;
        try {
            if(System.nanoTime()-lastCleanup>Duration.ofMinutes(2).toNanos()) {
                lastCleanup=System.nanoTime();
                int removed=disk.reconcile(leases);
                if(removed>0) metrics.counter("invitemagic.video.orphans.cleaned").increment(removed);
            }
            leases.claim(owner).ifPresent(this::run);
        } catch(IOException | RuntimeException e) {
            LOG.warn("event=video_poll_failed type={}",e.getClass().getSimpleName());
        }
    }

    private void run(VideoLeases.Claim claim) {
        busy.set(true);
        var halted=new AtomicBoolean(!running.get());
        long deadline=System.nanoTime()+Duration.ofSeconds(limits.attemptSeconds()).toNanos();
        var heartbeat=heartbeats.scheduleWithFixedDelay(()->{
            try { if(!leases.heartbeat(claim)) halted.set(true); }
            catch(RuntimeException e) { halted.set(true); }
        },limits.heartbeatSeconds(),limits.heartbeatSeconds(),TimeUnit.SECONDS);
        var timer=Timer.start(metrics);
        var phases=new PhaseTiming(metrics);
        metrics.counter("invitemagic.video.attempts").increment();
        var control=new VideoEncoder.Control() {
            @Override public void check() {
                if(!running.get() || halted.get() || Thread.currentThread().isInterrupted()) throw new VideoStopped();
                if(System.nanoTime()-deadline>=0) throw VideoFailure.retry(Failure.ATTEMPT_EXPIRED);
            }
            @Override public void update(Phase phase,int progress) {
                check();
                if(!leases.progress(claim,phase,progress)) throw new VideoStopped();
                phases.enter(phase);
            }
        };

        boolean moved=false;
        try {
            control.check();
            var payload=leases.snapshot(claim);
            var snapshot=codec.decode(payload.json(),payload.digest());
            var attempt=disk.createAttempt(claim.key());
            Metadata asset=encoder.encode(snapshot,attempt,control);
            control.update(Phase.PUBLISHING,98);
            moved=true;
            disk.publish(claim.key(),attempt,asset);
            control.check();
            if(!leases.complete(claim,asset)) throw new VideoStopped();
            metrics.counter("invitemagic.video.completed").increment();
            metrics.summary("invitemagic.video.output.bytes").record(asset.byteCount());
            LOG.info("event=video_completed jobId={} attempt={}",claim.id(),claim.attempt());
            cleanup(claim,false);
        } catch(VideoStopped e) {
            finishFailure(claim,VideoFailure.retry(Failure.ATTEMPT_EXPIRED),moved);
        } catch(VideoFailure e) {
            finishFailure(claim,e,moved);
        } catch(IOException | RuntimeException e) {
            finishFailure(claim,VideoFailure.retry(Failure.STORAGE_FAILED),moved);
        } finally {
            heartbeat.cancel(false);
            busy.set(false);
            phases.finish();
            timer.stop(metrics.timer("invitemagic.video.attempt.duration"));
        }
    }

    private void finishFailure(VideoLeases.Claim claim,VideoFailure failure,boolean moved) {
        // If publication committed but the DB response was lost, fencing makes fail return false.
        // In that case the reconciler checks the committed reference before removing files.
        if(leases.fail(claim,failure)) {
            metrics.counter("invitemagic.video.attempt.stopped","code",failure.code.name()).increment();
            cleanup(claim,moved);
            LOG.info("event=video_attempt_stopped jobId={} code={} attempt={}",claim.id(),failure.code,claim.attempt());
        }
    }

    private void cleanup(VideoLeases.Claim claim,boolean removeFinal) {
        try { disk.cleanup(claim.key(),removeFinal); }
        catch(IOException e) { LOG.warn("event=video_attempt_cleanup_deferred"); }
    }

    private static final class PhaseTiming {
        private final MeterRegistry registry;
        private Phase phase=Phase.PREFLIGHT;
        private long start=System.nanoTime();

        PhaseTiming(MeterRegistry registry) { this.registry=registry; }
        void enter(Phase next) {
            if(next==phase) return;
            finish();
            phase=next;
            start=System.nanoTime();
        }
        void finish() {
            registry.timer("invitemagic.video.phase.duration","phase",phase.name())
                    .record(System.nanoTime()-start,TimeUnit.NANOSECONDS);
        }
    }
}
