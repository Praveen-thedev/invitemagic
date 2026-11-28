package com.invitemagic.cinematic;

import com.invitemagic.rendering.CinematicText;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import org.apache.batik.anim.dom.SVGDOMImplementation;
import org.apache.batik.transcoder.TranscoderInput;
import org.apache.batik.transcoder.TranscoderOutput;
import org.apache.batik.transcoder.image.PNGTranscoder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.w3c.dom.Document;

@Component
final class SceneRenderer {
    private static final int MAX_PNG_BYTES = 2 * 1024 * 1024;
    private final Semaphore capacity = new Semaphore(2);

    byte[] render(CinematicTemplateRegistry.Registered template, SceneResolver.ResolvedScene scene, String locale) {
        if (!capacity.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Cinematic preview capacity reached; retry shortly");
        }
        try {
            var canvas = template.template().canvas();
            Document svg = TrustedCinematicSvg.parse(template.artwork(scene.layoutAssetId()));
            var batik = SVGDOMImplementation.getDOMImplementation().createDocument(TrustedCinematicSvg.NS,"svg",null);
            batik.replaceChild(batik.importNode(svg.getDocumentElement(),true),batik.getDocumentElement());
            var root = batik.getDocumentElement();
            root.setAttribute("width",Integer.toString(canvas.width()));
            root.setAttribute("height",Integer.toString(canvas.height()));

            for (var box : scene.definition().textSlots()) {
                String text = scene.text().get(box.slot());
                if (text == null) continue;
                for (String outline : CinematicText.paths(text,Locale.forLanguageTag(locale),box.y(),box.width(),
                        box.height(),box.fontSize(),box.minFontSize(),box.lines())) {
                    var path = batik.createElementNS(TrustedCinematicSvg.NS,"path");
                    path.setAttribute("fill",box.fill());
                    path.setAttribute("d",outline);
                    root.appendChild(path);
                }
            }

            var transcoder = new PNGTranscoder() {
                @Override public BufferedImage createImage(int width, int height) {
                    if (width != canvas.width() || height != canvas.height() || (long) width * height > 600_000) {
                        throw new IllegalArgumentException("Cinematic canvas exceeds bounds");
                    }
                    return super.createImage(width,height);
                }
            };
            transcoder.addTranscodingHint(PNGTranscoder.KEY_WIDTH,(float)canvas.width());
            transcoder.addTranscodingHint(PNGTranscoder.KEY_HEIGHT,(float)canvas.height());
            transcoder.addTranscodingHint(PNGTranscoder.KEY_EXECUTE_ONLOAD,Boolean.FALSE);
            transcoder.addTranscodingHint(PNGTranscoder.KEY_ALLOWED_SCRIPT_TYPES,"");
            transcoder.addTranscodingHint(PNGTranscoder.KEY_ALLOW_EXTERNAL_RESOURCES,Boolean.FALSE);

            try (var png = new BoundedPng()) {
                transcoder.transcode(new TranscoderInput(batik),new TranscoderOutput(png));
                return png.toByteArray();
            }
        } catch (CinematicText.Overflow e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Scene text is too long for this cinematic layout");
        } catch (Exception e) {
            // Batik exceptions can contain document content. Return a constant reason and no exception detail.
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"Cinematic scene could not be rendered");
        } finally {
            capacity.release();
        }
    }

    private static final class BoundedPng extends ByteArrayOutputStream {
        @Override public synchronized void write(int value) {
            check(1);
            super.write(value);
        }

        @Override public synchronized void write(byte[] bytes, int offset, int length) {
            check(length);
            super.write(bytes,offset,length);
        }

        private void check(int length) {
            if (length > MAX_PNG_BYTES - count) throw new IllegalArgumentException("Cinematic PNG exceeds bounds");
        }
    }
}
