package com.invitemagic.rendering;

import org.springframework.core.io.ClassPathResource;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.PathIterator;
import java.io.IOException;
import java.text.AttributedString;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Java shapes the script once; Batik paints the resulting outlines without host font fallback. */
final class ShapedCardText {
    private static final Font NOTO = loadFont();
    private static final FontRenderContext CONTEXT = new FontRenderContext(null, true, true);
    private static final int WIDTH = 900;

    private ShapedCardText() {}

    static String outline(String text, double center, double baseline, float size, String fill, int maxLines) {
        if (text == null || text.isBlank()) return "";
        String content = text.replaceAll("[\\r\\n\\t]+", " ");
        Font font = NOTO.deriveFont(size);
        var attributed = new AttributedString(content);
        attributed.addAttribute(TextAttribute.FONT, font);
        Font fallback = new Font(Font.SERIF, Font.PLAIN, 1).deriveFont(size);
        for (int start = font.canDisplayUpTo(content); start >= 0 && start < content.length();) {
            int end = start + Character.charCount(content.codePointAt(start));
            attributed.addAttribute(TextAttribute.FONT, fallback, start, end);
            start = font.canDisplayUpTo(new java.text.StringCharacterIterator(content), end, content.length());
        }
        var breaker = new LineBreakMeasurer(attributed.getIterator(),
                BreakIterator.getLineInstance(Locale.forLanguageTag("hi")), CONTEXT);
        List<TextLayout> lines = new ArrayList<>();
        while (breaker.getPosition() < content.length()) {
            lines.add(breaker.nextLayout(lines.size() + 1 == maxLines ? Float.MAX_VALUE : WIDTH));
        }
        var svg = new StringBuilder("<g fill=\"").append(fill).append("\"><title>")
                .append(XmlTextEscaper.escape(text)).append("</title>");
        double spacing = Math.min(size * 1.15, 55);
        double firstBaseline = baseline - spacing * (lines.size() - 1) / 2;
        for (int i = 0; i < lines.size(); i++) {
            var layout = lines.get(i);
            var bounds = layout.getBounds();
            double scale = Math.min(1, WIDTH / Math.max(1, bounds.getWidth()));
            if (lines.size() > 1) scale = Math.min(scale, (spacing - 3) / Math.max(1, bounds.getHeight()));
            var transform = new AffineTransform();
            transform.translate(center - bounds.getCenterX() * scale, firstBaseline + spacing * i);
            transform.scale(scale, scale);
            svg.append("<path d=\"").append(path(layout.getOutline(transform))).append("\"/>");
        }
        return svg.append("</g>").toString();
    }

    static Font bundledFont() { return NOTO; }

    static String path(Shape shape) {
        var result = new StringBuilder();
        var iterator = shape.getPathIterator(null);
        double[] points = new double[6];
        while (!iterator.isDone()) {
            int segment = iterator.currentSegment(points);
            result.append("MLQCZ".charAt(segment));
            int length = switch (segment) {
                case PathIterator.SEG_MOVETO, PathIterator.SEG_LINETO -> 2;
                case PathIterator.SEG_QUADTO -> 4;
                case PathIterator.SEG_CUBICTO -> 6;
                default -> 0;
            };
            for (int i = 0; i < length; i++) result.append(Math.round(points[i] * 100) / 100.0).append(' ');
            iterator.next();
        }
        return result.toString();
    }

    private static Font loadFont() {
        try (var input = new ClassPathResource("fonts/NotoSansDevanagari-Regular.ttf").getInputStream()) {
            return Font.createFont(Font.TRUETYPE_FONT, input);
        } catch (IOException | FontFormatException e) {
            throw new IllegalStateException("Cannot load the invitation font", e);
        }
    }
}
