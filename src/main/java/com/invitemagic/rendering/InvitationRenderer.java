package com.invitemagic.rendering;

import com.invitemagic.event.WeddingEvent;
import com.invitemagic.personalization.Artwork;
import com.invitemagic.personalization.Personalization.Art;
import com.invitemagic.personalization.Personalization.Design;

import org.apache.batik.transcoder.TranscoderInput;
import org.apache.batik.transcoder.TranscoderOutput;
import org.apache.batik.transcoder.image.PNGTranscoder;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;

import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

@Component
public class InvitationRenderer {

    //private static final String DEFAULT_TEMPLATE = "ROYAL_GOLD";

    private final SvgTemplateRenderer svgTemplateRenderer;

    public InvitationRenderer(
            SvgTemplateRenderer svgTemplateRenderer) {

        this.svgTemplateRenderer = svgTemplateRenderer;
    }

    public record GeneratedFiles(Path png, Path pdf) {}

    public void preflightLayout(WeddingEvent event,String code,CardLanguage language) {
        if(com.invitemagic.cinematic.PremiumFamilies.forCard(code)!=null) createSvg(event,code,language,null);
    }

    public void preflightLayout(WeddingEvent event,String code,CardLanguage language,Design design) {
        if(design==null) preflightLayout(event,code,language);
        else createSvg(event,code,language,design);
    }

    public GeneratedFiles render(
            WeddingEvent event,
            Long invitationId,
            String templateCode,
            Path outputDirectory) throws Exception {
        return renderCard(event, invitationId, templateCode, outputDirectory, CardLanguage.EN,null);
    }

    public GeneratedFiles render(WeddingEvent event, Long invitationId, String templateCode, Path outputDirectory,
            CardLanguage language) throws Exception {
        return language == CardLanguage.EN ? render(event, invitationId, templateCode, outputDirectory)
                : renderCard(event, invitationId, templateCode, outputDirectory, language,null);
    }

    public GeneratedFiles render(WeddingEvent event, Long invitationId, String templateCode, Path outputDirectory,
            CardLanguage language,Art art) throws Exception {
        return art==null?render(event,invitationId,templateCode,outputDirectory,language)
                :renderCard(event,invitationId,templateCode,outputDirectory,language,art);
    }

    private GeneratedFiles renderCard(WeddingEvent event, Long invitationId, String templateCode,
            Path outputDirectory, CardLanguage language,Art art) throws Exception {

        Files.createDirectories(outputDirectory);

        String svg = createSvg(event, templateCode, language,art==null?null:art.design());

        Path pngPath = outputDirectory.resolve(
                "invitation-" + invitationId + ".png"
        );

        Path pdfPath = outputDirectory.resolve(
                "invitation-" + invitationId + ".pdf"
        );

        renderPng(svg, pngPath,art);
        renderPdf(pngPath, pdfPath);

        return new GeneratedFiles(pngPath, pdfPath);
    }

    private String createSvg(WeddingEvent event, String templateCode, CardLanguage language,Design design) {

        String bride = event.getBrideName();
        String groom = event.getGroomName();

        String date = language.format(event.getWeddingDate());

        String venue = event.getVenue() == null
                ? ""
                : event.getVenue();

        String city = event.getCity();

        if (city != null && !city.isBlank()) {
            venue = venue.isBlank()
                    ? city
                    : venue + ", " + city;
        }

        return svgTemplateRenderer.render(
                templateCode,
                bride,
                groom,
                date,
                venue,
                language,design
        );
    }

    private void renderPng(String svg, Path pngPath,Art art)
            throws Exception {

        PNGTranscoder transcoder = new PNGTranscoder() {
            @Override public void writeImage(BufferedImage image,TranscoderOutput output)
                    throws org.apache.batik.transcoder.TranscoderException {
                Artwork.cardPhoto(image,art);
                super.writeImage(image,output);
            }
        };
        if(art!=null) {
            transcoder.addTranscodingHint(PNGTranscoder.KEY_EXECUTE_ONLOAD,Boolean.FALSE);
            transcoder.addTranscodingHint(PNGTranscoder.KEY_ALLOW_EXTERNAL_RESOURCES,Boolean.FALSE);
        }

        try (
                InputStream input = new ByteArrayInputStream(
                        svg.getBytes(StandardCharsets.UTF_8)
                );

                OutputStream output = Files.newOutputStream(pngPath)
        ) {

            transcoder.transcode(
                    new TranscoderInput(input),
                    new TranscoderOutput(output)
            );
        }
    }

    private void renderPdf(Path pngPath, Path pdfPath)
            throws Exception {

        BufferedImage image = ImageIO.read(pngPath.toFile());

        if (image == null) {
            throw new IOException(
                    "Could not read generated PNG: " + pngPath
            );
        }

        try (PDDocument document = new PDDocument()) {

            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);

            var pdfImage = LosslessFactory.createFromImage(
                    document, image
            );

            float pageWidth = page.getMediaBox().getWidth();
            float pageHeight = page.getMediaBox().getHeight();

            float scale = Math.min(
                    pageWidth / image.getWidth(),
                    pageHeight / image.getHeight()
            );

            float width = image.getWidth() * scale;
            float height = image.getHeight() * scale;

            float x = (pageWidth - width) / 2;
            float y = (pageHeight - height) / 2;

            try (PDPageContentStream content =
                         new PDPageContentStream(document, page)) {

                content.drawImage(pdfImage, x, y, width, height);
            }

            document.save(pdfPath.toFile());
        }
    }
}
