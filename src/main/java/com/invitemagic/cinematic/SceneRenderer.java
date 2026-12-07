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
    // One HD frame weighs four preview frames. The pool permits two previews alongside one HD render.
    private final Semaphore pixelBudget = new Semaphore(6);

    byte[] render(CinematicTemplateRegistry.Registered template, SceneResolver.ResolvedScene scene, String locale) {
        if (!capacity.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Cinematic preview capacity reached; retry shortly");
        }
        try {
            var canvas=template.template().canvas();
            return render(template,scene.layoutAssetId(),scene.definition(),scene.text(),locale,
                    canvas.width(),canvas.height(),600_000,MAX_PNG_BYTES,1);
        } finally {
            capacity.release();
        }
    }

    byte[] renderVideo(CinematicTemplateRegistry.Registered template, VideoSnapshot.Scene scene, String locale) {
        return render(template,scene.asset(),template.template().scene(scene.kind()),scene.text(),locale,
                1080,1920,2_073_600,8*1024*1024,4);
    }

    void validateStudioLayout(SceneResolver.Plan plan,String locale) {
        if(!capacity.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                "Cinematic preview capacity reached; retry shortly");
        try {
            for(var scene:plan.scenes()) {
                try {
                    for(var box:scene.definition().textSlots()) {
                        String text=scene.text().get(box.slot());
                        if(text!=null) CinematicText.paths(text,Locale.forLanguageTag(locale),box.y(),box.width(),
                                box.height(),box.fontSize(),box.minFontSize(),box.lines());
                    }
                } catch(CinematicText.Overflow e) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Scene text is too long: "+scene.manifest().sceneKey());
                }
            }
        } finally {
            capacity.release();
        }
    }

    private byte[] render(CinematicTemplateRegistry.Registered template,String asset,CinematicTemplate.SceneDefinition definition,
            java.util.Map<CinematicTemplate.Slot,String> textSlots,String locale,int width,int height,
            int pixels,int maxBytes,int weight) {
        if(!pixelBudget.tryAcquire(weight)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Cinematic preview capacity reached; retry shortly");
        }
        try {
            Document svg = TrustedCinematicSvg.parse(template.artwork(asset));
            var batik = SVGDOMImplementation.getDOMImplementation().createDocument(TrustedCinematicSvg.NS,"svg",null);
            batik.replaceChild(batik.importNode(svg.getDocumentElement(),true),batik.getDocumentElement());
            var root = batik.getDocumentElement();
            root.setAttribute("width",Integer.toString(width));
            root.setAttribute("height",Integer.toString(height));

            for (var box : definition.textSlots()) {
                String text = textSlots.get(box.slot());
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
                @Override public BufferedImage createImage(int outputWidth, int outputHeight) {
                    if (outputWidth != width || outputHeight != height || (long) outputWidth * outputHeight > pixels) {
                        throw new IllegalArgumentException("Cinematic canvas exceeds bounds");
                    }
                    return super.createImage(outputWidth,outputHeight);
                }
            };
            transcoder.addTranscodingHint(PNGTranscoder.KEY_WIDTH,(float)width);
            transcoder.addTranscodingHint(PNGTranscoder.KEY_HEIGHT,(float)height);
            transcoder.addTranscodingHint(PNGTranscoder.KEY_EXECUTE_ONLOAD,Boolean.FALSE);
            transcoder.addTranscodingHint(PNGTranscoder.KEY_ALLOWED_SCRIPT_TYPES,"");
            transcoder.addTranscodingHint(PNGTranscoder.KEY_ALLOW_EXTERNAL_RESOURCES,Boolean.FALSE);

            try (var png = new BoundedPng(maxBytes)) {
                transcoder.transcode(new TranscoderInput(batik),new TranscoderOutput(png));
                return png.toByteArray();
            }
        } catch (CinematicText.Overflow e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Scene text is too long for this cinematic layout");
        } catch (Exception e) {
            // Batik exceptions can contain document content. Return a constant reason and no exception detail.
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"Cinematic scene could not be rendered");
        } finally {
            pixelBudget.release(weight);
        }
    }

    private static final class BoundedPng extends ByteArrayOutputStream {
        private final int limit;

        BoundedPng(int limit) { this.limit=limit; }
        @Override public synchronized void write(int value) {
            check(1);
            super.write(value);
        }

        @Override public synchronized void write(byte[] bytes, int offset, int length) {
            check(length);
            super.write(bytes,offset,length);
        }

        private void check(int length) {
            if (length > limit - count) throw new IllegalArgumentException("Cinematic PNG exceeds bounds");
        }
    }
}
