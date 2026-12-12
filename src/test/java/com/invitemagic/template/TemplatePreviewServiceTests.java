package com.invitemagic.template;

import com.invitemagic.rendering.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TemplatePreviewServiceTests {
    @Test void standardThumbnailChecksActiveCatalogOnceAndPreservesCache() {
        var templates = mock(TemplateService.class);
        var template = mock(InvitationTemplate.class);
        when(template.getTemplateCode()).thenReturn("ROYAL_GOLD");
        when(templates.requireAvailableActiveTemplate("ROYAL_GOLD")).thenReturn(template);
        var svg = mock(SvgTemplateRenderer.class);
        when(svg.renderPreview("ROYAL_GOLD")).thenReturn("sample");
        var png = mock(PreviewPngRenderer.class);
        when(png.render("sample")).thenReturn(new byte[]{1});
        var limits = PreviewProperties.defaults();
        var previews = new TemplatePreviewService(templates, svg, png, new PreviewCache(limits), limits);
        assertArrayEquals(new byte[]{1}, previews.collectionThumbnail("ROYAL_GOLD", CardLanguage.EN));
        verify(templates, times(1)).requireAvailableActiveTemplate("ROYAL_GOLD");
        assertArrayEquals(new byte[]{1}, previews.collectionThumbnail("ROYAL_GOLD", CardLanguage.EN));
        verify(templates, times(2)).requireAvailableActiveTemplate("ROYAL_GOLD");
        verify(png, times(1)).render("sample");

        when(templates.requireAvailableActiveTemplate("ROYAL_GOLD"))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST));
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> previews.collectionThumbnail("ROYAL_GOLD", CardLanguage.EN)).getStatusCode().value());
        verify(png, times(1)).render("sample");
    }

    @Test void cacheHitsStillValidateActivityAndSvgRevisionChangesMissCache() {
        var templates = mock(TemplateService.class);
        var template = mock(InvitationTemplate.class);
        when(template.getTemplateCode()).thenReturn("ROYAL_GOLD");
        when(templates.requireAvailableActiveTemplate("ROYAL_GOLD")).thenReturn(template);
        var svg = mock(SvgTemplateRenderer.class);
        when(svg.renderPreview("ROYAL_GOLD")).thenReturn("revision-one", "revision-one", "revision-two");
        var png = mock(PreviewPngRenderer.class);
        when(png.render(anyString())).thenAnswer(call -> call.getArgument(0, String.class).getBytes(StandardCharsets.UTF_8));
        var limits = PreviewProperties.defaults();
        var previews = new TemplatePreviewService(templates, svg, png, new PreviewCache(limits), limits);
        byte[] first = previews.generatePreview("ROYAL_GOLD");
        assertArrayEquals(first, previews.generatePreview("ROYAL_GOLD"));
        assertFalse(java.util.Arrays.equals(first, previews.generatePreview("ROYAL_GOLD")));
        verify(png, times(2)).render(anyString());
        when(templates.requireAvailableActiveTemplate("ROYAL_GOLD"))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST));
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> previews.generatePreview("ROYAL_GOLD")).getStatusCode().value());
        verify(templates, times(4)).requireAvailableActiveTemplate("ROYAL_GOLD");
        verify(png, times(2)).render(anyString());
    }

    @Test void admittedRequestCountIsBoundedAndRecoversAfterRender() throws Exception {
        var templates = mock(TemplateService.class);
        var template = mock(InvitationTemplate.class);
        when(template.getTemplateCode()).thenReturn("ROYAL_GOLD");
        when(templates.requireAvailableActiveTemplate("ROYAL_GOLD")).thenReturn(template);
        var svg = mock(SvgTemplateRenderer.class);
        when(svg.renderPreview("ROYAL_GOLD")).thenReturn("sample");
        var png = mock(PreviewPngRenderer.class);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(png.render("sample")).thenAnswer(call -> {
            entered.countDown();
            if (!release.await(3, TimeUnit.SECONDS)) throw new IllegalStateException("Test timeout");
            return new byte[]{1};
        });
        var limits = new PreviewProperties(10, 100, 2, 100, 1000, 100, 100, 10000,
                1, 1, 1000, 2, 60, 2);
        var previews = new TemplatePreviewService(templates, svg, png, new PreviewCache(limits), limits);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var first = pool.submit(() -> previews.generatePreview("ROYAL_GOLD"));
            try {
                assertTrue(entered.await(2, TimeUnit.SECONDS));
                assertEquals(503, assertThrows(ResponseStatusException.class,
                        () -> previews.generatePreview("ROYAL_GOLD")).getStatusCode().value());
            } finally { release.countDown(); }
            assertArrayEquals(new byte[]{1}, first.get(3, TimeUnit.SECONDS));
        }
        assertArrayEquals(new byte[]{1}, previews.generatePreview("ROYAL_GOLD"));
        verify(png, times(1)).render("sample");
    }
}
