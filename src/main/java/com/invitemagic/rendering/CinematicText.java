package com.invitemagic.rendering;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.font.FontRenderContext;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.io.IOException;
import java.text.AttributedString;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.core.io.ClassPathResource;

/** Shapes names and copy to paths using only the two fonts shipped with the template engine. */
public final class CinematicText {
    private static final Font LATIN = latin();
    private static final Font DEVANAGARI = ShapedCardText.bundledFont();
    private static final FontRenderContext CONTEXT = new FontRenderContext(null,true,true);

    private CinematicText() {}

    public record Prepared(String text, boolean hasReplacement) { }

    public static Prepared prepare(String input) {
        String text = input.replaceAll("(?U)\\s+", " ").strip();
        var result = new StringBuilder();
        boolean replaced = false;
        var boundaries = BreakIterator.getCharacterInstance(Locale.ROOT);
        boundaries.setText(text);
        int start = boundaries.first();
        for (int end = boundaries.next(); end != BreakIterator.DONE; start = end, end = boundaries.next()) {
            String cluster = text.substring(start,end);
            if (font(cluster) == null) {
                result.append("[?]");
                replaced = true;
            } else {
                result.append(cluster);
            }
        }
        return new Prepared(result.toString(),replaced);
    }

    public static List<String> paths(String text, Locale locale, int top, int width, int height,
            int preferred, int minimum, int maxLines) {
        return paths(text,locale,top,width,height,preferred,minimum,maxLines,false);
    }

    public static List<String> paths(String text, Locale locale, int top, int width, int height,
            int preferred, int minimum, int maxLines,boolean italic) {
        if (text.isBlank()) return List.of();
        for (int size = preferred; ; size = Math.max(minimum,size - 3)) {
            var lines = fit(text,locale,size,width,maxLines,italic);
            double blockHeight = lines.stream().mapToDouble(line -> line.getAscent() + line.getDescent()).sum()
                    + size * .10 * Math.max(0,lines.size()-1);
            if (!lines.isEmpty() && blockHeight <= height) {
                var outlines = new ArrayList<String>(lines.size());
                double y = top + (height - blockHeight) / 2;
                for (var line : lines) {
                    var bounds = line.getBounds();
                    var transform = AffineTransform.getTranslateInstance(540 - bounds.getCenterX(), y + line.getAscent());
                    outlines.add(ShapedCardText.path(line.getOutline(transform)));
                    y += line.getAscent() + line.getDescent() + size * .10;
                }
                return List.copyOf(outlines);
            }
            if (size == minimum) throw new Overflow();
        }
    }

    private static List<TextLayout> fit(String text, Locale locale, int size, int width, int maxLines,boolean italic) {
        var attributed = new AttributedString(text);
        var boundaries = BreakIterator.getCharacterInstance(locale);
        boundaries.setText(text);
        int start = boundaries.first();
        for (int end = boundaries.next(); end != BreakIterator.DONE; start = end, end = boundaries.next()) {
            var face = font(text.substring(start,end));
            Font selected=face == null ? LATIN : face;
            attributed.addAttribute(TextAttribute.FONT, italic && selected==LATIN?selected.deriveFont(Font.ITALIC,(float)size)
                    :selected.deriveFont((float)size),start,end);
        }
        var breaker = new LineBreakMeasurer(attributed.getIterator(),BreakIterator.getLineInstance(locale),CONTEXT);
        var lines = new ArrayList<TextLayout>();
        while (breaker.getPosition() < text.length() && lines.size() < maxLines) {
            int position = breaker.getPosition();
            int offset = breaker.nextOffset(width,text.length(),true);
            if (offset == position) offset = breaker.nextOffset(width);
            if (!boundaries.isBoundary(offset)) offset = boundaries.preceding(offset);
            if (offset <= position) return List.of();
            var line = breaker.nextLayout(width,offset,false);
            if (line == null || breaker.getPosition() != offset || line.getBounds().getWidth() > width + .5) return List.of();
            lines.add(line);
        }
        return breaker.getPosition() == text.length() ? lines : List.of();
    }

    private static Font font(String cluster) {
        boolean indic = cluster.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.DEVANAGARI);
        Font preferred = indic ? DEVANAGARI : LATIN;
        Font alternate = indic ? LATIN : DEVANAGARI;
        if (covers(preferred,cluster)) return preferred;
        if (covers(alternate,cluster)) return alternate;
        return null;
    }

    private static boolean covers(Font font, String cluster) {
        return cluster.codePoints().allMatch(cp -> font.canDisplay(cp) || cp == 0x200C || cp == 0x200D);
    }

    private static Font latin() {
        try (var input = new ClassPathResource("fonts/Lora-Variable.ttf").getInputStream()) {
            return Font.createFont(Font.TRUETYPE_FONT,input);
        } catch (IOException | FontFormatException e) {
            throw new IllegalStateException("Bundled cinematic font could not be loaded");
        }
    }

    public static final class Overflow extends RuntimeException {}
}
