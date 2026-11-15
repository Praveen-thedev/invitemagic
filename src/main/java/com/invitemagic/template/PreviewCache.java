package com.invitemagic.template;

import com.invitemagic.rendering.PreviewPngRenderer;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Bounded LRU byte cache with expire-after-write and a single in-flight load per key. */
@Component
public class PreviewCache {
    private record Entry(byte[] bytes, long created) {}
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(16, .75f, true);
    private final Map<String, CompletableFuture<byte[]>> flights = new HashMap<>();
    private final PreviewProperties limits;
    private final LongSupplier nanos;
    private long weight;

    @Autowired public PreviewCache(PreviewProperties limits) { this(limits, System::nanoTime); }
    PreviewCache(PreviewProperties limits, LongSupplier nanos) { this.limits = limits; this.nanos = nanos; }

    public byte[] get(String key, Supplier<byte[]> loader) {
        CompletableFuture<byte[]> flight;
        boolean owner;
        synchronized (this) {
            expire();
            Entry cached = entries.get(key);
            if (cached != null) return cached.bytes().clone();
            flight = flights.get(key);
            owner = flight == null;
            if (owner) {
                // Also bound direct callers: no unbounded in-flight key collection.
                if (flights.size() >= limits.maxConcurrentRequests()) throw PreviewPngRenderer.busy();
                flight = new CompletableFuture<>();
                flights.put(key, flight);
            }
        }
        if (owner) {
            try {
                byte[] result = loader.get().clone();
                if (result.length == 0 || result.length > limits.maxPngBytes()) {
                    throw new IllegalArgumentException("Invalid preview output size");
                }
                synchronized (this) {
                    expire();
                    if (result.length <= limits.cacheMaxBytes()) {
                        entries.put(key, new Entry(result, nanos.getAsLong()));
                        weight += result.length;
                        while (weight > limits.cacheMaxBytes() || entries.size() > limits.cacheMaxEntries()) {
                            var oldest = entries.entrySet().iterator();
                            weight -= oldest.next().getValue().bytes().length;
                            oldest.remove();
                        }
                    }
                }
                flight.complete(result);
            } catch (Throwable failure) {
                flight.completeExceptionally(failure);
            } finally {
                synchronized (this) { flights.remove(key); }
            }
        }
        try {
            return flight.get(limits.coalesceWaitMillis(), TimeUnit.MILLISECONDS).clone();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw PreviewPngRenderer.busy();
        } catch (TimeoutException e) {
            // A timed-out follower must not cancel the shared render.
            throw PreviewPngRenderer.busy();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException failure) throw failure;
            if (e.getCause() instanceof Error failure) throw failure;
            throw new IllegalStateException("Preview rendering failed", e.getCause());
        }
    }

    private void expire() {
        long now = nanos.getAsLong();
        var iterator = entries.values().iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next();
            if (now - entry.created() >= TimeUnit.SECONDS.toNanos(limits.cacheTtlSeconds())) {
                weight -= entry.bytes().length;
                iterator.remove();
            }
        }
    }
}
