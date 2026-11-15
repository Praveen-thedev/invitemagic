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

    private final TemplateService templateService;
    private final SvgTemplateRenderer svgTemplateRenderer;

    public TemplatePreviewService(
            TemplateService templateService,
            SvgTemplateRenderer svgTemplateRenderer) {

        this.templateService = templateService;
        this.svgTemplateRenderer = svgTemplateRenderer;
    }

    @Transactional(readOnly = true)
    public byte[] generatePreview(String templateCode) throws Exception {

        // 1. Validate template against database
        InvitationTemplate template = templateService.requireAvailableActiveTemplate(templateCode);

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
