package com.invitemagic.rendering;

import com.invitemagic.template.PreviewProperties;
import org.apache.batik.transcoder.TranscoderInput;
import org.apache.batik.transcoder.TranscoderOutput;
import org.apache.batik.transcoder.image.PNGTranscoder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Semaphore;

/** Public sample previews only. Private invitation generation does not use this renderer. */
@Component
public class PreviewPngRenderer {
    private final PreviewProperties limits;
    private final Semaphore renders;

    public PreviewPngRenderer(PreviewProperties limits) {
        this.limits = limits;
        this.renders = new Semaphore(limits.maxConcurrentRenders());
    }

    public byte[] render(String svg) {
        return render(svg,null);
    }

    public byte[] render(String svg,java.util.function.Consumer<BufferedImage> overlay) {
        if (!renders.tryAcquire()) throw busy();
        try {
            if (svg.length() > limits.maxSvgBytes()) throw new IllegalArgumentException("Preview SVG exceeds limit");
            byte[] source = svg.getBytes(StandardCharsets.UTF_8);
            if (source.length > limits.maxSvgBytes()) throw new IllegalArgumentException("Preview SVG exceeds limit");
            PNGTranscoder transcoder = new PNGTranscoder() {
                @Override public void writeImage(BufferedImage image,TranscoderOutput output)
                        throws org.apache.batik.transcoder.TranscoderException {
                    if(overlay!=null) overlay.accept(image);
                    super.writeImage(image,output);
                }
                @Override public BufferedImage createImage(int width, int height) {
                    if (width < 1 || height < 1 || width > limits.maxWidth() || height > limits.maxHeight()
                            || (long) width * height > limits.maxPixels()) {
                        throw new IllegalArgumentException("Preview dimensions exceed limit");
                    }
                    return super.createImage(width, height);
                }
            };
            transcoder.addTranscodingHint(PNGTranscoder.KEY_MAX_WIDTH, (float) limits.maxWidth());
            transcoder.addTranscodingHint(PNGTranscoder.KEY_MAX_HEIGHT, (float) limits.maxHeight());
            if(overlay!=null) {
                transcoder.addTranscodingHint(PNGTranscoder.KEY_EXECUTE_ONLOAD,Boolean.FALSE);
                transcoder.addTranscodingHint(PNGTranscoder.KEY_ALLOW_EXTERNAL_RESOURCES,Boolean.FALSE);
            }
            try (var input = new ByteArrayInputStream(source); var output = new LimitedOutput(limits.maxPngBytes())) {
                transcoder.transcode(new TranscoderInput(input), new TranscoderOutput(output));
                return output.toByteArray();
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Template preview cannot be rendered within limits", e);
        } finally {
            renders.release();
        }
    }

    public static ResponseStatusException busy() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Preview capacity reached; retry later");
    }

    private static final class LimitedOutput extends ByteArrayOutputStream {
        private final int maximum;
        LimitedOutput(int maximum) { super(Math.min(maximum, 8192)); this.maximum = maximum; }
        private void check(int amount) {
            if (amount > maximum - count) throw new IllegalArgumentException("Preview PNG exceeds limit");
        }
        @Override public synchronized void write(int value) { check(1); super.write(value); }
        @Override public synchronized void write(byte[] bytes, int offset, int length) {
            check(length); super.write(bytes, offset, length);
        }
    }
}
