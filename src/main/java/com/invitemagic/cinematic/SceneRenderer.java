package com.invitemagic.cinematic;

import com.invitemagic.rendering.CinematicText;
import com.invitemagic.personalization.Artwork;
import com.invitemagic.personalization.Personalization;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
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
        return render(template,scene,locale,null);
    }

    byte[] render(CinematicTemplateRegistry.Registered template, SceneResolver.ResolvedScene scene, String locale,Personalization.Art art) {
        if (!capacity.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Cinematic preview capacity reached; retry shortly");
        }
        try {
            var canvas=template.template().canvas();
            return render(template,scene.layoutAssetId(),scene.definition(),scene.text(),locale,
                    canvas.width(),canvas.height(),600_000,MAX_PNG_BYTES,1,art);
        } finally {
            capacity.release();
        }
    }

    byte[] renderVideo(CinematicTemplateRegistry.Registered template, VideoSnapshot.Scene scene, String locale,Personalization.Art art) {
        return render(template,scene.asset(),template.template().scene(scene.kind()),scene.text(),locale,
                1080,1920,2_073_600,8*1024*1024,4,art);
    }

    void validateStudioLayout(SceneResolver.Plan plan,String locale,Personalization.Design design) {
        if(!capacity.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                "Cinematic preview capacity reached; retry shortly");
        try {
            for(var scene:plan.scenes()) {
                try {
                    layout(scene.definition(),scene.text(),locale,design);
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
            int pixels,int maxBytes,int weight,Personalization.Art art) {
        if(!pixelBudget.tryAcquire(weight)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Cinematic preview capacity reached; retry shortly");
        }
        try {
            var design=art==null?null:art.design();
            byte[] artwork=template.artwork(asset);
            if(design!=null) artwork=Artwork.recolor(new String(artwork,StandardCharsets.UTF_8),design).getBytes(StandardCharsets.UTF_8);
            Document svg = TrustedCinematicSvg.parse(artwork);
            var batik = SVGDOMImplementation.getDOMImplementation().createDocument(TrustedCinematicSvg.NS,"svg",null);
            batik.replaceChild(batik.importNode(svg.getDocumentElement(),true),batik.getDocumentElement());
            var root = batik.getDocumentElement();
            root.setAttribute("width",Integer.toString(width));
            root.setAttribute("height",Integer.toString(height));

            for(var outline:layout(definition,textSlots,locale,design)) {
                var path=batik.createElementNS(TrustedCinematicSvg.NS,"path");
                path.setAttribute("fill",outline.fill());
                path.setAttribute("d",outline.path());
                root.appendChild(path);
            }

            var transcoder = new PNGTranscoder() {
                @Override public void writeImage(BufferedImage image,TranscoderOutput output)
                        throws org.apache.batik.transcoder.TranscoderException {
                    if(definition.kind()==CinematicTemplate.SceneKind.OPENING) Artwork.openingPhoto(image,art);
                    super.writeImage(image,output);
                }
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

    private static List<Artwork.TextPath> layout(CinematicTemplate.SceneDefinition definition,
            java.util.Map<CinematicTemplate.Slot,String> textSlots,String locale,Personalization.Design design) {
        var paths=new ArrayList<Artwork.TextPath>();
        var language=Locale.forLanguageTag(locale);
        for(var slot:definition.textSlots()) {
            String text=textSlots.get(slot.slot());
            if(slot.slot()==CinematicTemplate.Slot.MONOGRAM) text=Artwork.movieMonogram(design,text);
            if(text==null) continue;
            String fill=design==null?slot.fill():Personalization.colors(design).getOrDefault(slot.fill(),slot.fill());
            for(String path:CinematicText.paths(text,language,slot.y(),slot.width(),slot.height(),slot.fontSize(),
                    slot.minFontSize(),slot.lines(),Personalization.italic(design)))paths.add(new Artwork.TextPath(path,fill));
        }
        if(design!=null && definition.kind()==CinematicTemplate.SceneKind.COUPLE_REVEAL) paths.addAll(Artwork.families(design,language,true,false));
        return paths;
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
