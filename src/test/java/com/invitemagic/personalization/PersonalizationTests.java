package com.invitemagic.personalization;

import com.invitemagic.event.WeddingEvent;
import com.invitemagic.rendering.CardLanguage;
import com.invitemagic.rendering.CinematicText;
import com.invitemagic.rendering.InvitationRenderer;
import com.invitemagic.rendering.SvgTemplateRenderer;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;
import static com.invitemagic.personalization.Personalization.*;
import static org.junit.jupiter.api.Assertions.*;

class PersonalizationTests {
    @TempDir Path output;
    private final CouplePhotoCodec codec=new CouplePhotoCodec(10485760,20000000);

    @Test void boundedDecoderValidatesSignaturesAndNormalizesExifAndPixels() throws Exception {
        byte[] png=picture("PNG",Color.PINK);
        byte[] jpeg=withExif(picture("JPEG",Color.ORANGE));
        var normalized=codec.normalize(new ByteArrayInputStream(jpeg),jpeg.length);
        assertEquals(80,normalized.width());assertEquals(120,normalized.height());
        assertFalse(new String(normalized.jpeg(),StandardCharsets.ISO_8859_1).contains("Exif"));
        assertEquals(digest(normalized.jpeg()),normalized.digest());
        assertEquals(120,codec.normalize(new ByteArrayInputStream(png),-1).width());
        byte[] rotatedPng=pngExif(png);
        assertEquals(80,codec.normalize(new ByteArrayInputStream(rotatedPng),rotatedPng.length).width());
        png[23]^=1;
        assertEquals(400,bad(codec,png));
        assertEquals(400,bad(codec,"<svg>not a photograph</svg>".getBytes(StandardCharsets.UTF_8)));
        assertEquals(400,bad(codec,java.util.Arrays.copyOf(jpeg,jpeg.length-2)));
        byte[] large=picture("PNG",Color.ORANGE);
        assertEquals(413,bad(new CouplePhotoCodec(1024,4096),large));
        assertEquals(413,assertThrows(ResponseStatusException.class,()->codec.normalize(InputStream.nullInputStream(),10485761)).getStatusCode().value());
    }

    @Test void typedPalettesAndCropsRejectForeignValuesAndKeepDeterministicSettings() {
        UUID id=UUID.randomUUID();
        var input=settings("LAVENDER","LORA_ITALIC","CUSTOM","अ · K",id,new Crop(100,900,1450));
        var settings=normalize(input,"FLORAL_ROMANCE_CARD","FLORAL_ROMANCE_01",1,true);
        var design=resolve("FLORAL_ROMANCE_CARD",settings,new PhotoPin(id,"a".repeat(64)));
        assertEquals(design,fromJson(json(design)));
        assertEquals(fingerprint(design),fingerprint(fromJson(json(design))));
        assertEquals("#493A61",ink(design));
        validatePinned(design,"FLORAL_ROMANCE_01",1);
        assertThrows(ResponseStatusException.class,()->validatePinned(design,"BLACK_GOLD_01",1));
        assertThrows(ResponseStatusException.class,()->normalize(input,"BLACK_GOLD_CARD",null,null,false));
        assertThrows(ResponseStatusException.class,()->normalize(settings("#abcd00","LORA","AUTO",null,null,null),"FLORAL_ROMANCE_CARD",null,null,false));
        assertThrows(ResponseStatusException.class,()->normalize(settings("ORIGINAL","LORA","CUSTOM","<A>",null,null),"FLORAL_ROMANCE_CARD",null,null,false));
        assertThrows(ResponseStatusException.class,()->new Crop(-1,500,1000).validate());
        assertThrows(ResponseStatusException.class,()->new Crop(500,500,3001).validate());
        var plane=new BufferedImage(200,100,BufferedImage.TYPE_INT_RGB);
        var canvas=plane.createGraphics();
        try {canvas.setColor(Color.RED);canvas.fillRect(0,0,100,100);canvas.setColor(Color.BLUE);canvas.fillRect(100,0,100,100);}
        finally {canvas.dispose();}
        assertEquals(Color.RED.getRGB(),Artwork.crop(plane,new Crop(0,0,1000)).getRGB(240,240));
        assertEquals(Color.BLUE.getRGB(),Artwork.crop(plane,new Crop(1000,0,1000)).getRGB(240,240));
        assertNotEquals(CinematicText.paths("Anaya",Locale.ENGLISH,0,600,100,48,24,1,false),
                CinematicText.paths("Anaya",Locale.ENGLISH,0,600,100,48,24,1,true));
    }

    @Test void rendersBothCuratedFamiliesForBothLanguagesThroughBatikAndPdfBox() throws Exception {
        var renderer=new InvitationRenderer(new SvgTemplateRenderer());
        var source=ImageIO.read(new ByteArrayInputStream(picture("PNG",Color.ORANGE)));
        for(String card:java.util.List.of("FLORAL_ROMANCE_CARD","BLACK_GOLD_CARD")) {
            boolean floral=card.startsWith("FLORAL");
            var photo=floral?UUID.randomUUID():null;
            var settings=normalize(settings(floral?"LAVENDER":"MIDNIGHT","LORA_ITALIC","AUTO",null,photo,
                    floral?new Crop(650,380,1300):null),card,null,null,false);
            var design=resolve(card,settings,floral?new PhotoPin(photo,"b".repeat(64)):null);
            var art=new Art(design,floral?Artwork.crop(source,settings.crop()):null);
            for(var language:CardLanguage.values()) {
                var wedding=new WeddingEvent(null,language==CardLanguage.HI?"अनाया श्रीवास्तव":"Anaya Sharma","कबीर Dev",
                        LocalDate.of(2099,2,15),"Gulmohar Courtyard","Jaipur");
                var pair=renderer.render(wedding,1L,card,output.resolve(card).resolve(language.code()),language,art);
                var png=ImageIO.read(pair.png().toFile());
                assertEquals(1080,png.getWidth());assertEquals(1350,png.getHeight());
                if(floral)assertEquals(Color.ORANGE.getRGB(),png.getRGB(540,460));
                try(var pdf=Loader.loadPDF(pair.pdf().toFile())) {assertEquals(1,pdf.getNumberOfPages());}
            }
        }
    }

    static byte[] picture(String format,Color color) throws IOException {
        var input=new BufferedImage(120,80,BufferedImage.TYPE_INT_RGB);
        var canvas=input.createGraphics();
        try {canvas.setColor(color);canvas.fillRect(0,0,120,80);}finally {canvas.dispose();}
        var bytes=new ByteArrayOutputStream();
        ImageIO.write(input,format,bytes);return bytes.toByteArray();
    }

    private static int bad(CouplePhotoCodec reader,byte[] bytes) {
        return assertThrows(ResponseStatusException.class,()->reader.normalize(new ByteArrayInputStream(bytes),bytes.length)).getStatusCode().value();
    }

    private static byte[] withExif(byte[] jpeg) throws IOException {
        var result=new ByteArrayOutputStream();
        result.write(jpeg,0,2);result.write(new byte[]{(byte)255,(byte)225,0,34,'E','x','i','f',0,0});
        result.write(tiffOrientation());result.write(jpeg,2,jpeg.length-2);return result.toByteArray();
    }

    private static byte[] pngExif(byte[] png) throws IOException {
        var result=new ByteArrayOutputStream();
        var bytes=new DataOutputStream(result);
        var exif=ByteBuffer.allocate(30).putInt(0x65584966).put(tiffOrientation()).array();
        var crc=new java.util.zip.CRC32();crc.update(exif);
        result.write(png,0,33);
        bytes.writeInt(26);bytes.write(exif);bytes.writeInt((int)crc.getValue());
        result.write(png,33,png.length-33);
        return result.toByteArray();
    }

    private static byte[] tiffOrientation() {
        var tiff=ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN);
        tiff.putShort((short)0x4949).putShort((short)42).putInt(8).putShort((short)1);
        tiff.putShort((short)274).putShort((short)3).putInt(1).putShort((short)6).putShort((short)0).putInt(0);
        return tiff.array();
    }

    private static Settings settings(String palette,String font,String monogram,String initials,UUID photo,Crop crop) {
        return new Settings(1,palette,font,monogram,initials,"With the Sharma family","देव परिवार के साथ",photo,crop);
    }
}
