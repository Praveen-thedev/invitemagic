package com.invitemagic.rendering;

import com.invitemagic.template.PreviewProperties;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import java.util.ArrayList;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class PreviewPngRendererTests {
    private static final String SVG = "<svg xmlns='http://www.w3.org/2000/svg' width='20' height='20'><rect width='20' height='20'/></svg>";
    private PreviewProperties limits(int bytes, long pixels, int svgBytes) {
        return new PreviewProperties(60, 10000000, 10, bytes, svgBytes, 1600, 2000, pixels,
                1, 16, 1000, 60, 60, 10000);
    }

    @Test void rejectsOversizedPngAndPixelCount() {
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> new PreviewPngRenderer(limits(10, 4000000, 1000000)).render(SVG)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> new PreviewPngRenderer(limits(2000000, 10, 1000000)).render(SVG)).getStatusCode().value());
    }

    @Test void releasesCapacityAfterInvalidInput() {
        var renderer = new PreviewPngRenderer(limits(2000000, 4000000, 200));
        assertThrows(ResponseStatusException.class, () -> renderer.render("x".repeat(201)));
        assertTrue(renderer.render(SVG).length > 0);
    }

    @Test void controlledEightClientBurstRejectsExcessTranscodes() throws Exception {
        var renderer = new PreviewPngRenderer(limits(2000000, 4000000, 1000000));
        String sample = new SvgTemplateRenderer().renderPreview("ROYAL_GOLD");
        var barrier = new CyclicBarrier(8);
        int completed = 0, rejected = 0;
        try (var pool = Executors.newFixedThreadPool(8)) {
            var futures = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < 8; i++) futures.add(pool.submit(() -> {
                barrier.await(3, TimeUnit.SECONDS);
                try { return renderer.render(sample).length > 0; }
                catch (ResponseStatusException e) { assertEquals(503, e.getStatusCode().value()); return false; }
            }));
            for (var future : futures) { if (future.get(5, TimeUnit.SECONDS)) completed++; else rejected++; }
        }
        assertTrue(completed >= 1);
        assertTrue(rejected >= 1);
        System.out.printf("PREVIEW_BURST clients=8 render_limit=1 completed=%d rejected_503=%d%n", completed, rejected);
    }
}
