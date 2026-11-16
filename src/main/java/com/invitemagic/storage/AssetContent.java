package com.invitemagic.storage;

import org.apache.pdfbox.Loader;
import javax.imageio.ImageIO;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.HexFormat;

/** Bounded format verification, shared by staging imports and legacy inventory. */
public final class AssetContent {
    private AssetContent(){}
    public static byte[] read(Path path,long maximum)throws IOException {
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(path))throw new IOException("Invalid asset file");
        try(var input=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){return read(input,maximum);}
    }
    public static byte[] read(InputStream input,long maximum)throws IOException {
        byte[] bytes=input.readNBytes(Math.toIntExact(maximum)+1);
        if(bytes.length==0||bytes.length>maximum)throw new IOException("Invalid asset size");
        return bytes;
    }
    public static void validate(byte[] bytes,AssetKind kind,long pixels)throws IOException {
        if(kind==AssetKind.PDF){try(var pdf=Loader.loadPDF(bytes)){if(pdf.getNumberOfPages()!=1)throw new IOException("Invalid PDF");}}
        else try(var input=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))){
            var readers=ImageIO.getImageReaders(input);if(!readers.hasNext())throw new IOException("Invalid PNG");
            var reader=readers.next();try{
                reader.setInput(input);
                if(!reader.getFormatName().equalsIgnoreCase("png")||(long)reader.getWidth(0)*reader.getHeight(0)>pixels)throw new IOException("Invalid PNG");
                var image=reader.read(0);if(image==null)throw new IOException("Invalid PNG");image.flush();
            }finally{reader.dispose();}
        }
    }
    public static String sha256(byte[] bytes){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
}
