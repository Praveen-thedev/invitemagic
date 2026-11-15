package com.invitemagic.template;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class PreviewCacheTests {
    static PreviewProperties limits(long ttl, long bytes, int entries) {
        return new PreviewProperties(ttl, bytes, entries, 100, 1000, 100, 100, 10000,
                2, 16, 1000, 2, 60, 2);
    }

    @Test void expiresEvictsByWeightAndNeverExposesStoredArrays() {
        AtomicLong time = new AtomicLong();
        var cache = new PreviewCache(limits(1, 4, 2), time::get);
        AtomicInteger renders = new AtomicInteger();
        java.util.function.Supplier<byte[]> load = () -> { renders.incrementAndGet(); return new byte[]{1, 2}; };
        byte[] first = cache.get("a", load);
        first[0] = 9;
        assertEquals(1, cache.get("a", load)[0]);
        cache.get("b", load);
        cache.get("a", load); // a becomes most recently used
        cache.get("c", load); // evicts b by byte weight
        cache.get("b", load);
        assertEquals(4, renders.get());
        time.set(TimeUnit.SECONDS.toNanos(1));
        cache.get("b", load);
        assertEquals(5, renders.get());
    }

    @Test void entryLimitAndOversizedItemsDoNotGrowCache() {
        var cache = new PreviewCache(limits(10, 4, 1));
        AtomicInteger calls = new AtomicInteger();
        java.util.function.Supplier<byte[]> load = () -> { calls.incrementAndGet(); return new byte[]{1}; };
        cache.get("a", load); cache.get("b", load); cache.get("a", load);
        assertEquals(3, calls.get());
        var small = new PreviewCache(limits(10, 1, 2));
        small.get("large", () -> new byte[]{1, 2});
        assertArrayEquals(new byte[]{3, 4}, small.get("large", () -> new byte[]{3, 4}));
    }

    @Test void sixConcurrentRequestsShareOneRender() throws Exception {
        var cache = new PreviewCache(limits(10, 100, 2));
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(6)) {
            var futures = new ArrayList<Future<byte[]>>();
            for (int i = 0; i < 6; i++) futures.add(pool.submit(() -> cache.get("gold", () -> {
                calls.incrementAndGet(); entered.countDown();
                try { if (!release.await(3, TimeUnit.SECONDS)) throw new IllegalStateException("Test timeout"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
                return new byte[]{1, 2, 3};
            })));
            try { assertTrue(entered.await(2, TimeUnit.SECONDS)); }
            finally { release.countDown(); }
            for (var future : futures) assertArrayEquals(new byte[]{1, 2, 3}, future.get(3, TimeUnit.SECONDS));
        }
        assertEquals(1, calls.get());
    }

    @Test void failuresAreNotCachedAndDoNotPoisonSingleFlight() {
        var cache = new PreviewCache(limits(10, 100, 2));
        assertThrows(IllegalArgumentException.class, () -> cache.get("a", () -> { throw new IllegalArgumentException(); }));
        assertArrayEquals(new byte[]{1}, cache.get("a", () -> new byte[]{1}));
    }

    @Test void followersTimeOutWithoutCancellingOwnerAndInFlightKeysAreBounded() throws Exception {
        var limits = new PreviewProperties(10, 100, 2, 100, 1000, 100, 100, 10000,
                1, 1, 20, 2, 60, 2);
        var cache = new PreviewCache(limits);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var owner = pool.submit(() -> cache.get("a", () -> {
                entered.countDown();
                try { if (!release.await(3, TimeUnit.SECONDS)) throw new IllegalStateException("Test timeout"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
                return new byte[]{1};
            }));
            try {
                assertTrue(entered.await(2, TimeUnit.SECONDS));
                assertEquals(503, assertThrows(org.springframework.web.server.ResponseStatusException.class,
                        () -> cache.get("a", () -> fail("Follower must not render"))).getStatusCode().value());
                assertEquals(503, assertThrows(org.springframework.web.server.ResponseStatusException.class,
                        () -> cache.get("b", () -> fail("New key must not exceed capacity"))).getStatusCode().value());
            } finally { release.countDown(); }
            assertArrayEquals(new byte[]{1}, owner.get(3, TimeUnit.SECONDS));
        }
        assertArrayEquals(new byte[]{1}, cache.get("a", () -> fail("Owner result must remain cached")));
    }
}
