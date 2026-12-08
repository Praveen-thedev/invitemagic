package com.invitemagic.cinematic;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
final class VideoContent {
    private static final Pattern BYTE_RANGE=Pattern.compile("(?i)bytes=([0-9]{0,19})-([0-9]{0,19})");
    private final VideoDisk disk;
    private final Semaphore streams=new Semaphore(4);

    VideoContent(VideoDisk disk) { this.disk=disk; }

    record Range(long first,long last) {
        long size() { return last-first+1; }
    }

    void serve(VideoJobStore.StoredVideo asset,HttpServletRequest request,HttpServletResponse response,
            boolean download) throws IOException {
        if(!streams.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Video download capacity reached");
        }
        try(var channel=open(asset)) {
            long length=asset.metadata().byteCount();
            String header=request.getHeader("If-Range")==null?request.getHeader("Range"):null;
            response.setHeader("Cache-Control","private, no-store");
            response.setHeader("Accept-Ranges","bytes");
            response.setHeader("X-Content-Type-Options","nosniff");
            response.setHeader("Referrer-Policy","no-referrer");
            var range=parse(header,length);
            if(range==null) {
                response.setStatus(416);
                response.setHeader("Content-Range","bytes */"+length);
                response.setContentLengthLong(0);
                return;
            }
            response.setContentType("video/mp4");
            response.setHeader("Content-Disposition",(download?"attachment":"inline")+"; filename=\"invitemagic-video.mp4\"");
            response.setContentLengthLong(range.size());
            if(header!=null) {
                response.setStatus(206);
                response.setHeader("Content-Range","bytes "+range.first()+"-"+range.last()+"/"+length);
            }
            if("HEAD".equals(request.getMethod())) return;
            channel.position(range.first());
            long remaining=range.size();
            var output=response.getOutputStream();
            var buffer=ByteBuffer.allocate(64*1024);
            while(remaining>0) {
                buffer.clear().limit((int)Math.min(remaining,buffer.capacity()));
                int read=channel.read(buffer);
                if(read<0) throw new IOException("Verified video length changed");
                output.write(buffer.array(),0,read);
                remaining-=read;
            }
        } finally { streams.release(); }
    }

    private java.nio.channels.FileChannel open(VideoJobStore.StoredVideo asset) {
        try { return disk.open(asset); }
        catch(IOException e) { throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Cinematic video file is unavailable"); }
    }

    void verify(VideoJobStore.StoredVideo asset) throws IOException {
        open(asset).close();
    }

    static Range parse(String value,long length) {
        if(value==null) return new Range(0,length-1);
        if(value.length()>45) return null;
        var match=BYTE_RANGE.matcher(value);
        if(!match.matches()) return null;
        String left=match.group(1),right=match.group(2);
        try {
            if(left.isEmpty()) {
                if(right.isEmpty()) return null;
                long suffix=Long.parseLong(right);
                return suffix<1 ? null : new Range(Math.max(0,length-suffix),length-1);
            }
            long first=Long.parseLong(left);
            long last=right.isEmpty()?length-1:Math.min(length-1,Long.parseLong(right));
            return first>=length || last<first ? null : new Range(first,last);
        } catch(NumberFormatException e) { return null; }
    }
}
