package com.invitemagic.template;

import com.invitemagic.rendering.SvgTemplateRenderer;
import org.apache.batik.transcoder.TranscoderInput;
import org.apache.batik.transcoder.TranscoderOutput;
import org.apache.batik.transcoder.image.PNGTranscoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

@Service
public class TemplatePreviewService {

    private final InvitationTemplateRepository templateRepository;
    private final SvgTemplateRenderer svgTemplateRenderer;

    public TemplatePreviewService(
            InvitationTemplateRepository templateRepository,
            SvgTemplateRenderer svgTemplateRenderer) {

        this.templateRepository = templateRepository;
        this.svgTemplateRenderer = svgTemplateRenderer;
    }

    @Transactional(readOnly = true)
    public byte[] generatePreview(String templateCode) throws Exception {

        // 1. Validate template against database
        InvitationTemplate template = templateRepository
                .findByTemplateCodeAndActiveTrue(templateCode)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.BAD_REQUEST, "Invalid or inactive template"
                ));

        // 2. Generate SVG with sample data
        String svg = svgTemplateRenderer.renderPreview(
                template.getTemplateCode()
        );

        // 3. Convert SVG to PNG in memory
        PNGTranscoder transcoder = new PNGTranscoder();

        try (
                ByteArrayInputStream input =
                        new ByteArrayInputStream(
                                svg.getBytes(StandardCharsets.UTF_8)
                        );
                ByteArrayOutputStream output =
                        new ByteArrayOutputStream()
        ) {

            transcoder.transcode(
                    new TranscoderInput(input),
                    new TranscoderOutput(output)
            );

            return output.toByteArray();
        }
    }
}
