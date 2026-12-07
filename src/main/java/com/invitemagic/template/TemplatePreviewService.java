package com.invitemagic.template;

import com.invitemagic.rendering.SvgTemplateRenderer;
import com.invitemagic.rendering.CardLanguage;
import com.invitemagic.rendering.PreviewPngRenderer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.Semaphore;

@Service
public class TemplatePreviewService {

    private final TemplateService templateService;
    private final SvgTemplateRenderer svgTemplateRenderer;
    private final PreviewPngRenderer pngRenderer;
    private final PreviewCache cache;
    private final PreviewProperties limits;
    private final Semaphore requests;

    public TemplatePreviewService(
            TemplateService templateService,
            SvgTemplateRenderer svgTemplateRenderer, PreviewPngRenderer pngRenderer,
            PreviewCache cache, PreviewProperties limits) {

        this.templateService = templateService;
        this.svgTemplateRenderer = svgTemplateRenderer;
        this.pngRenderer = pngRenderer;
        this.cache = cache;
        this.limits = limits;
        this.requests = new Semaphore(limits.maxConcurrentRequests());
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public byte[] generatePreview(String templateCode) {
        return generatePreview(templateCode, CardLanguage.EN);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public byte[] generatePreview(String templateCode, CardLanguage language) {
        if (!requests.tryAcquire()) throw PreviewPngRenderer.busy();
        try {
            String code = templateService.requireAvailableActiveTemplate(templateCode).getTemplateCode();
            String svg = language == CardLanguage.EN ? svgTemplateRenderer.renderPreview(code) : svgTemplateRenderer.renderPreview(code, language);
            if (svg.length() > limits.maxSvgBytes()) {
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.BAD_REQUEST, "Template preview exceeds limits");
            }
            String key = "preview-png-v2:" + code + ':' + language.code() + ':' + digest(svg) + ':' + limits.maxWidth()
                    + ':' + limits.maxHeight() + ':' + limits.maxPixels();
            return cache.get(key, () -> pngRenderer.render(svg));
        } finally {
            requests.release();
        }
    }

    public String studioRevision(String templateCode) {
        String code=templateService.requireAvailableActiveTemplate(templateCode).getTemplateCode();
        return svgTemplateRenderer.studioRevision(code);
    }

    public byte[] privatePreview(com.invitemagic.invitation.generation.GenerationRequest data) {
        if (!requests.tryAcquire()) throw PreviewPngRenderer.busy();
        try {
            String code=templateService.requireAvailableActiveTemplate(data.code()).getTemplateCode();
            String venue=data.city()==null?data.venue():data.venue()+", "+data.city();
            return pngRenderer.render(svgTemplateRenderer.render(code,data.bride(),data.groom(),
                    data.language().format(data.date()),venue,data.language()));
        } finally {
            requests.release();
        }
    }

    private static String digest(String svg) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(svg.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
