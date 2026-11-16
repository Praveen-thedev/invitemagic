package com.invitemagic;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

/** Valid, distinct old/new immutable fixture bytes. Not production data. */
public final class TestAssets {
    private TestAssets(){}
    private static final byte[] OLD_PNG=png(0xAA9900),NEW_PNG=png(0x0099AA),OLD_PDF=pdf(1),NEW_PDF=pdf(2);
    private static byte[] png(int color){try(var out=new ByteArrayOutputStream()){
        var image=new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB);for(int x=0;x<2;x++)for(int y=0;y<2;y++)image.setRGB(x,y,color);
        ImageIO.write(image,"png",out);return out.toByteArray();
    }catch(IOException e){throw new ExceptionInInitializerError(e);}}
    private static byte[] pdf(int variant){try(var doc=new PDDocument();var out=new ByteArrayOutputStream()){
        doc.addPage(new PDPage(new PDRectangle(595+variant,842)));doc.save(out);return out.toByteArray();
    }catch(IOException e){throw new ExceptionInInitializerError(e);}}
    public static byte[] oldPng(){return OLD_PNG.clone();}public static byte[] oldPdf(){return OLD_PDF.clone();}
    public static byte[] newPng(){return NEW_PNG.clone();}public static byte[] newPdf(){return NEW_PDF.clone();}
}
