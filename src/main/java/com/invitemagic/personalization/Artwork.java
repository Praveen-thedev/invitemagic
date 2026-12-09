package com.invitemagic.personalization;

import com.invitemagic.cinematic.MonogramGenerator;
import com.invitemagic.rendering.CinematicText;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import static com.invitemagic.personalization.Personalization.*;

/** Fixed, versioned layout. Customer fields never become SVG attributes or resource URLs. */
public final class Artwork {
    public record Box(int top,int width,int height,int size,int minimum,int lines) {}
    public record TextPath(String path,String fill) {}
    private static final Map<String,Box> PHOTO_CARD=Map.of(
            "CARD_TITLE",new Box(211,680,70,50,32,2), "BRIDE_NAME",new Box(656,742,92,66,33,2),
            "CARD_AND",new Box(749,520,41,30,24,1), "GROOM_NAME",new Box(791,742,92,66,33,2),
            "WEDDING_DATE",new Box(900,742,65,40,24,2), "VENUE",new Box(973,735,100,34,20,3));

    private Artwork() {}

    public static Box photoCardBox(String slot) { return PHOTO_CARD.get(slot); }

    public static String recolor(String svg,Design design) {
        if(design==null) return svg;
        for(var change:colors(design).entrySet()) svg=svg.replace("\""+change.getKey()+"\"","\""+change.getValue()+"\"");
        return svg;
    }

    public static List<TextPath> outlines(String value, Locale locale,Box box,String fill,Design design) {
        if(value==null || value.isBlank()) return List.of();
        return CinematicText.paths(CinematicText.prepare(value).text(),locale,box.top(),box.width(),box.height(),box.size(),
                box.minimum(),box.lines(),italic(design)).stream().map(path->new TextPath(path,fill)).toList();
    }

    public static List<TextPath> families(Design design,Locale locale,boolean cinema,boolean portrait) {
        var paths=new ArrayList<TextPath>();
        int top=cinema?1310:portrait?1077:1130;
        int height=cinema?76:50;
        int size=cinema?36:28;
        paths.addAll(outlines(design.settings().firstFamily(),locale,new Box(top,700,height,size,18,2),ink(design),design));
        paths.addAll(outlines(design.settings().secondFamily(),locale,new Box(top+height,700,height,size,18,2),ink(design),design));
        return paths;
    }

    public static String cardMonogram(Design design,String bride,String groom,Locale locale) {
        return switch(design.settings().monogram()) {
            case "AUTO" -> MonogramGenerator.generate(bride,groom,locale);
            case "CUSTOM" -> design.settings().initials();
            default -> null;
        };
    }

    public static String movieMonogram(Design design,String original) {
        if(design==null)return original;
        return switch(design.settings().monogram()) {
            case "HIDE" -> null;
            case "CUSTOM" -> design.settings().initials();
            default -> original;
        };
    }

    static BufferedImage crop(BufferedImage source,Crop crop) {
        crop.validate();
        double edge=Math.min(source.getWidth(),source.getHeight())*1000.0/crop.zoom();
        double x=(source.getWidth()-edge)*crop.x()/1000;
        double y=(source.getHeight()-edge)*crop.y()/1000;
        int size=480;
        var result=new BufferedImage(size,size,BufferedImage.TYPE_INT_RGB);
        var graphics=result.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            double scale=size/edge;
            graphics.drawImage(source,new AffineTransform(scale,0,0,scale,-x*scale,-y*scale),null);
        } finally {graphics.dispose();}
        return result;
    }

    public static void cardPhoto(BufferedImage image,Art art) { paint(image,art,389,320,302); }
    public static void openingPhoto(BufferedImage image,Art art) { paint(image,art,350,1180,380); }

    private static void paint(BufferedImage image,Art art,int x,int y,int size) {
        if(art==null || art.photo()==null) return;
        var graphics=image.createGraphics();
        try {
            double scale=image.getWidth()/1080.0;
            graphics.scale(scale,scale);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setColor(Color.decode(accent(art.design())));
            graphics.fillRect(x-5,y-5,size+10,size+10);
            graphics.drawImage(art.photo(),x,y,size,size,null);
        } finally {graphics.dispose();}
    }
}
