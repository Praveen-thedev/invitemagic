package com.invitemagic.template;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.rendering.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;
import org.springframework.web.context.WebApplicationContext;
import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "app.preview.requests-per-window=3")
@ContextConfiguration(initializers = AuthTestInitializer.class)
class PreviewPerformanceIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired TemplatePreviewService previews;
    @Autowired PlatformTransactionManager manager;
    @MockitoSpyBean SvgTemplateRenderer svg;
    @MockitoSpyBean PreviewPngRenderer png;
    @MockitoSpyBean InvitationTemplateRepository repository;
    private MockMvc mvc;
    private String sample;

    @BeforeEach void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        sample = svg.renderPreview("ROYAL_GOLD") + "<!--" + UUID.randomUUID() + "-->";
        doReturn(sample).when(svg).renderPreview("ROYAL_GOLD");
        clearInvocations(png);
        doAnswer(call -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "Transcoding must not hold a DB transaction");
            return call.callRealMethod();
        }).when(png).render(anyString());
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder preview(String client) {
        return get("/api/v1/templates/ROYAL_GOLD/preview").with(request -> {
            request.setRemoteAddr(client); return request;
        });
    }

    @Test void coldAndWarmEndpointRequestsReturnValidPngWithOneTranscode() throws Exception {
        String client = UUID.randomUUID().toString();
        long started = System.nanoTime();
        byte[] first = mvc.perform(preview(client)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsByteArray();
        long cold = System.nanoTime() - started;
        assertNotNull(ImageIO.read(new ByteArrayInputStream(first)));
        started = System.nanoTime();
        for (int i = 0; i < 2; i++) assertArrayEquals(first,
                mvc.perform(preview(client)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        long warm = System.nanoTime() - started;
        verify(png, times(1)).render(sample);
        System.out.printf("PREVIEW_MEASUREMENT cold_us=%d warm_two_total_us=%d actual_transcodes=1 requests=3 png_bytes=%d%n",
                cold / 1000, warm / 1000, first.length);
    }

    @Test void cachedPreviewCannotBypassDeactivationAndInvalidCodeIs400() throws Exception {
        previews.generatePreview("ROYAL_GOLD");
        doReturn(Optional.empty()).when(repository).findByTemplateCodeAndActiveTrue("ROYAL_GOLD");
        mvc.perform(preview(UUID.randomUUID().toString())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/templates/DOES_NOT_EXIST/preview")).andExpect(status().isBadRequest());
        verify(png, times(1)).render(sample);
    }

    @Test void rateLimitIsPerRemoteAddressAndDoesNotBlockCatalogOrPrivateSecurity() throws Exception {
        String a = UUID.randomUUID().toString(), b = UUID.randomUUID().toString();
        for (int i = 0; i < 3; i++) mvc.perform(preview(a).header("X-Forwarded-For", "same-value"))
                .andExpect(status().isOk());
        mvc.perform(preview(a).header("X-Forwarded-For", "spoofed-new-value"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "60"));
        mvc.perform(preview(b).header("X-Forwarded-For", "same-value")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/templates").with(request -> { request.setRemoteAddr(a); return request; }))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/invitations")).andExpect(status().isUnauthorized());
    }

    @Test void suspendsCallerTransactionBeforeRendering() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            assertTrue(previews.generatePreview("ROYAL_GOLD").length > 0);
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive(), "Caller transaction must resume");
        });
        verify(png, times(1)).render(sample);
    }

    @Test void standardThumbnailSuspendsCallerTransactionBeforeRendering() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            assertTrue(previews.collectionThumbnail("ROYAL_GOLD", CardLanguage.EN).length > 0);
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
        });
        verify(png, times(1)).render(sample);
    }

    @Test void sixConcurrentServiceRequestsCoalesceWithoutDatabaseTransaction() throws Exception {
        var barrier = new CyclicBarrier(6);
        try (var pool = Executors.newFixedThreadPool(6)) {
            var futures = new ArrayList<Future<byte[]>>();
            for (int i = 0; i < 6; i++) futures.add(pool.submit(() -> {
                barrier.await(3, TimeUnit.SECONDS);
                return previews.generatePreview("ROYAL_GOLD");
            }));
            byte[] expected = futures.getFirst().get(5, TimeUnit.SECONDS);
            for (var future : futures) assertArrayEquals(expected, future.get(5, TimeUnit.SECONDS));
        }
        verify(png, times(1)).render(sample);
    }
}
