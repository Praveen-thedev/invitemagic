package com.invitemagic.template;

import com.invitemagic.rendering.SvgTemplateRenderer;
import com.invitemagic.rendering.CardLanguage;
import com.invitemagic.rendering.PreviewPngRenderer;
import com.invitemagic.cinematic.PremiumFamilies;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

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
        return renderPublicPreview(() -> templateService.requireAvailableActiveTemplate(templateCode).getTemplateCode(), language);
    }

    private byte[] renderPublicPreview(Supplier<String> resolveCode, CardLanguage language) {
        if (!requests.tryAcquire()) throw PreviewPngRenderer.busy();
        try {
            String code = resolveCode.get();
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

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public byte[] collectionThumbnail(String templateCode,CardLanguage language) {
        String code=templateService.requireAvailableActiveTemplate(templateCode).getTemplateCode();
        var family=PremiumFamilies.forCard(code);
        if(family==null) return renderPublicPreview(() -> code,language);
        String path=PremiumFamilies.thumbnailResource(family,language.code());
        try(var input=new ClassPathResource(path).getInputStream()) {
            int maximum=128*1024;
            byte[] image=input.readNBytes(maximum+1);
            if(image.length==0 || image.length>maximum) throw new java.io.IOException("Thumbnail outside permitted bounds");
            return image;
        } catch(java.io.IOException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Template design is unavailable");
        }
    }

    public byte[] privatePreview(com.invitemagic.invitation.generation.GenerationRequest data) {
        return privatePreview(data,null);
    }

    public byte[] privatePreview(com.invitemagic.invitation.generation.GenerationRequest data,
            com.invitemagic.personalization.Personalization.Art art) {
        if (!requests.tryAcquire()) throw PreviewPngRenderer.busy();
        try {
            String code=templateService.requireAvailableActiveTemplate(data.code()).getTemplateCode();
            String venue=data.city()==null?data.venue():data.venue()+", "+data.city();
            String svg=svgTemplateRenderer.render(code,data.bride(),data.groom(),data.language().format(data.date()),
                    venue,data.language(),art==null?null:art.design());
            return art==null?pngRenderer.render(svg):pngRenderer.render(svg,image->com.invitemagic.personalization.Artwork.cardPhoto(image,art));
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
