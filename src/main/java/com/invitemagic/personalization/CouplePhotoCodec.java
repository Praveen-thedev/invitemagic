package com.invitemagic.personalization;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.concurrent.Semaphore;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public final class CouplePhotoCodec {
    private static final int MAX_SIZE=1280;
    private static final byte[] PNG={(byte)137,80,78,71,13,10,26,10};
    private final Semaphore processors=new Semaphore(2);
    private final int bytes;
    private final long pixels;

    public CouplePhotoCodec(@Value("${app.personalization.max-upload-bytes:10485760}") int bytes,
            @Value("${app.personalization.max-upload-pixels:20000000}") long pixels) {
        if(bytes<1024 || bytes>10485760 || pixels<4096 || pixels>20000000) throw new IllegalArgumentException("Photo limits exceed the supported range");
        this.bytes=bytes;this.pixels=pixels;
    }

    public record Normalized(byte[] jpeg,int width,int height,String digest) {}

    public Normalized normalize(InputStream input,long length) {
        if(length>bytes) throw tooLarge();
        if(!processors.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Photo processing is busy; retry shortly");
        try {
            byte[] source=input.readNBytes(bytes+1);
            if(source.length>bytes) throw tooLarge();
            String format=format(source);
            int orientation=format.equals("JPEG")?orientation(source):checkPng(source);
            var iterator=ImageIO.getImageReadersByFormatName(format);
            if(!iterator.hasNext()) throw invalid();
            var reader=iterator.next();
            try(var stream=new MemoryCacheImageInputStream(new ByteArrayInputStream(source))) {
                reader.addIIOReadWarningListener((ignored,message)->{throw invalid();});
                reader.setInput(stream,true,true);
                int width=reader.getWidth(0),height=reader.getHeight(0);
                if(width<1 || height<1 || width>12000 || height>12000 || (long)width*height>pixels) throw tooLarge();
                var param=reader.getDefaultReadParam();
                int sample=(Math.max(width,height)+MAX_SIZE-1)/MAX_SIZE;
                param.setSourceSubsampling(sample,sample,0,0);
                BufferedImage decoded=reader.read(0,param);
                if(decoded==null || Math.min(decoded.getWidth(),decoded.getHeight())<32) throw invalid();
                BufferedImage image=orient(decoded,orientation);
                var output=new ByteArrayOutputStream();
                if(!ImageIO.write(image,"JPEG",output) || output.size()>2*1024*1024) throw tooLarge();
                byte[] jpeg=output.toByteArray();
                return new Normalized(jpeg,image.getWidth(),image.getHeight(),Personalization.digest(jpeg));
            } finally { reader.dispose(); }
        } catch(IOException|IllegalArgumentException|IndexOutOfBoundsException e) { throw invalid(); }
        finally { processors.release(); }
    }

    private static String format(byte[] data) {
        if(data.length<16) throw invalid();
        if(Arrays.equals(data,0,8,PNG,0,8)) return "PNG";
        if((data[0]&255)==255 && (data[1]&255)==216 && (data[2]&255)==255
                && (data[data.length-2]&255)==255 && (data[data.length-1]&255)==217) return "JPEG";
        throw invalid();
    }

    private static int checkPng(byte[] data) {
        var bytes=ByteBuffer.wrap(data);
        int offset=8;boolean image=false;
        Integer orientation=null;
        for(int chunks=0;offset<=data.length-12 && chunks<8192;chunks++) {
            int length=bytes.getInt(offset),type=bytes.getInt(offset+4);
            if(length<0 || length>data.length-offset-12 || (offset==8 && (type!=0x49484452 || length!=13)) || type==0x6163544c) throw invalid();
            var crc=new CRC32();crc.update(data,offset+4,length+4);
            if((int)crc.getValue()!=bytes.getInt(offset+8+length)) throw invalid();
            if(type==0x49444154) image=true;
            if(type==0x65584966) { // eXIf
                if(orientation!=null) throw invalid();
                orientation=tiff(ByteBuffer.wrap(data,offset+8,length).slice());
            }
            offset+=12+length;
            if(type==0x49454e44) {
                if(length!=0 || offset!=data.length || !image) throw invalid();
                return orientation==null?1:orientation;
            }
        }
        throw invalid();
    }

    static int orientation(byte[] data) {
        for(int start=2;start<data.length-4;) {
            if((data[start++]&255)!=255) throw invalid();
            while(start<data.length && (data[start]&255)==255) start++;
            if(start>=data.length-2) throw invalid();
            int marker=data[start++]&255;
            if(marker==0xda) return 1;
            int length=((data[start]&255)<<8)|(data[start+1]&255);
            if(length<2 || length>data.length-start) throw invalid();
            if(marker==0xe1 && length>=16 && data[start+2]=='E' && data[start+3]=='x' && data[start+4]=='i'
                    && data[start+5]=='f' && data[start+6]==0 && data[start+7]==0) {
                return tiff(ByteBuffer.wrap(data,start+8,length-8).slice());
            }
            start+=length;
        }
        return 1;
    }

    private static int tiff(ByteBuffer tiff) {
        if(tiff.remaining()<8) throw invalid();
        short order=tiff.getShort(0);
        if(order==(short)0x4949)tiff.order(ByteOrder.LITTLE_ENDIAN);
        else if(order!=(short)0x4d4d)throw invalid();
        int offset=tiff.getInt(4);
        if(tiff.getShort(2)!=42 || offset<8 || offset>tiff.limit()-2) throw invalid();
        int entries=Short.toUnsignedInt(tiff.getShort(offset));
        if(entries>(tiff.limit()-offset-2)/12) throw invalid();
        for(int i=0;i<entries;i++) {
            int base=offset+2+i*12;
            if(Short.toUnsignedInt(tiff.getShort(base))!=274) continue;
            int result=tiff.getShort(base+8);
            if(tiff.getShort(base+2)!=3 || tiff.getInt(base+4)!=1 || result<1 || result>8) throw invalid();
            return result;
        }
        return 1;
    }

    static BufferedImage orient(BufferedImage input,int orientation) {
        int width=input.getWidth(),height=input.getHeight();
        boolean turn=orientation>=5;
        var result=new BufferedImage(turn?height:width,turn?width:height,BufferedImage.TYPE_INT_RGB);
        var rgb=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
        var canvas=rgb.createGraphics();
        try {canvas.setColor(Color.WHITE);canvas.fillRect(0,0,width,height);canvas.drawImage(input,0,0,null);}
        finally {canvas.dispose();}
        for(int y=0;y<height;y++) for(int x=0;x<width;x++) {
            int dx=switch(orientation){case 2,3->width-1-x;case 5,8->y;case 6,7->height-1-y;default->x;};
            int dy=switch(orientation){case 3,4->height-1-y;case 5,6->x;case 7,8->width-1-x;default->y;};
            result.setRGB(dx,dy,rgb.getRGB(x,y));
        }
        return result;
    }

    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Upload a valid JPEG or PNG photograph"); }
    private static ResponseStatusException tooLarge() { return new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,"Photo exceeds the upload or pixel limit"); }
}
