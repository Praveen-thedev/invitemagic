package com.invitemagic.cinematic;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static com.invitemagic.cinematic.VideoDtos.*;

@Component
final class VideoVerifier {
    private final MediaProcessRunner processes;
    private final VideoTools tools;
    private final VideoProperties limits;
    private final JsonMapper json;

    VideoVerifier(MediaProcessRunner processes,VideoTools tools,VideoProperties limits,JsonMapper json) {
        this.processes=processes;this.tools=tools;this.limits=limits;this.json=json;
    }

    Metadata verify(Path directory,VideoTimeline timeline,boolean music,Runnable guard) throws IOException {
        Path file=directory.resolve(VideoDisk.OUTPUT);
        if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)) throw invalid();
        long size=Files.size(file);
        if(size<1024 || size>limits.maxBytes()) throw invalid();
        var inspection=processes.run(tools.probe(),List.of("-hide_banner","-v","error","-protocol_whitelist","file,pipe",
                "-of","json","-show_streams","-show_format",VideoDisk.OUTPUT),directory,guard,null);
        if(inspection.exit()!=0) throw invalid();
        validate(inspection.stdout(),timeline,music,size);
        try(var channel=FileChannel.open(file,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)) {
            fastStart(channel,size);
            return new Metadata(size,VideoDisk.checksum(channel),timeline.durationMs(),timeline.frames(),
                    1080,1920,30,"h264",music?"aac":null);
        }
    }

    void validate(String raw,VideoTimeline timeline,boolean music,long size) {
        try {
            JsonNode data=json.readTree(raw);
            var streams=data.path("streams");
            if(!streams.isArray() || streams.size()!=(music?2:1)) throw invalid();
            var video=streams.get(0);
            double seconds=timeline.frames()/30.0;
            if(!has(video,"codec_type","video") || !has(video,"codec_name","h264") || !has(video,"pix_fmt","yuv420p")
                    || !has(video,"r_frame_rate","30/1") || !has(video,"avg_frame_rate","30/1")
                    || !has(video,"sample_aspect_ratio","1:1") || !has(video,"color_space","bt709")
                    || !has(video,"color_transfer","bt709") || !has(video,"color_primaries","bt709") || !has(video,"color_range","tv")
                    || video.path("width").asInt()!=1080 || video.path("height").asInt()!=1920
                    || Integer.parseInt(video.path("nb_frames").asText())!=timeline.frames()
                    || !within(video,"duration",seconds,.034) || !within(video,"start_time",0,.001)) throw invalid();
            if(music) {
                var audio=streams.get(1);
                if(!has(audio,"codec_type","audio") || !has(audio,"codec_name","aac") || !has(audio,"profile","LC")
                        || !has(audio,"sample_rate","48000") || audio.path("channels").asInt()!=2
                        || !within(audio,"duration",seconds,.046)) throw invalid();
            }
            var container=data.path("format");
            if(!container.path("format_name").asText().contains("mp4") || !within(container,"duration",seconds,.046)
                    || Long.parseLong(container.path("size").asText())!=size) throw invalid();
        } catch (RuntimeException e) { throw invalid(); }
    }

    static void fastStart(FileChannel file,long size) throws IOException {
        long offset=0;
        boolean moov=false,ftyp=false,mdat=false;
        for(int boxes=0; offset+8<=size && boxes<64; boxes++) {
            var header=ByteBuffer.allocate(16);
            header.limit(8);
            file.position(offset);
            while(header.hasRemaining()) if(file.read(header)==-1) throw invalid();
            header.flip();
            long length=Integer.toUnsignedLong(header.getInt());
            int type=header.getInt();
            int minimum=8;
            if(length==1) {
                header.clear().limit(8);
                while(header.hasRemaining()) if(file.read(header)==-1) throw invalid();
                length=header.flip().getLong();
                minimum=16;
            }
            if(length<minimum || length>size-offset) throw invalid();
            if(type==0x66747970) ftyp=true;
            if(type==0x6d6f6f76) moov=true;
            if(type==0x6d646174) {
                if(!moov || length<=minimum) throw invalid();
                mdat=true;
            }
            offset+=length;
        }
        if(offset!=size || !moov || !ftyp || !mdat) throw invalid();
    }

    private static boolean has(JsonNode object,String key,String value) { return value.equals(object.path(key).asText()); }
    private static boolean within(JsonNode object,String key,double expected,double tolerance) {
        return Math.abs(Double.parseDouble(object.path(key).asText())-expected)<=tolerance;
    }
    private static VideoFailure invalid() { return VideoFailure.permanent(Failure.INVALID_VIDEO); }
}
