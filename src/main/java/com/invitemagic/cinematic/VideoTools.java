package com.invitemagic.cinematic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
class VideoTools {
    private final Path ffmpeg;
    private final Path ffprobe;
    private final boolean available;

    VideoTools(VideoProperties properties,MediaProcessRunner processes) {
        Path encoder=null,probe=null;
        boolean valid=false;
        if(properties.enabled()) {
            try {
                encoder=trusted(properties.ffmpeg());
                probe=trusted(properties.ffprobe());
                int major=major(check(processes,encoder,"-version"),"ffmpeg");
                if(major<6 || major!=major(check(processes,probe,"-version"),"ffprobe")) throw new IOException("Unsupported video tools");
                String encoders=check(processes,encoder,"-encoders");
                if(!listed(encoders,"libx264") || !listed(encoders,"aac")) throw new IOException("Missing video encoders");
                String filters=check(processes,encoder,"-filters");
                for(String filter:List.of("zoompan","blend","scale","setsar","setparams","atrim","afade","volume")) {
                    if(!listed(filters,filter)) throw new IOException("Missing video filters");
                }
                valid=true;
                LoggerFactory.getLogger(VideoTools.class).info("event=video_tools_ready major={}",major);
            } catch(Exception e) {
                LoggerFactory.getLogger(VideoTools.class).warn("event=video_tools_unavailable type={}",e.getClass().getSimpleName());
            }
        }
        ffmpeg=encoder;
        ffprobe=probe;
        available=valid;
    }

    boolean available() { return available && Files.isExecutable(ffmpeg) && Files.isExecutable(ffprobe); }
    Path encoder() { return ffmpeg; }
    Path probe() { return ffprobe; }

    private static Path trusted(String configured) throws IOException {
        Path path=Path.of(configured);
        if(!path.isAbsolute()) throw new IOException("Video executable must have an absolute path");
        path=path.toRealPath();
        if(!Files.isRegularFile(path) || !Files.isExecutable(path)) throw new IOException("Video executable is unavailable");
        return path;
    }

    private static int major(String version,String name) throws IOException {
        var match=Pattern.compile("^"+name+" version (?:n)?([0-9]{1,2})\\.",Pattern.MULTILINE).matcher(version);
        if(!match.find()) throw new IOException("Unsupported video executable identification");
        return Integer.parseInt(match.group(1));
    }

    private static boolean listed(String list,String name) {
        return Pattern.compile("(?m)^\\s*[A-Z.]+\\s+"+Pattern.quote(name)+"\\s").matcher(list).find();
    }

    private static String check(MediaProcessRunner processes,Path tool,String command) throws IOException {
        long deadline=System.nanoTime()+Duration.ofSeconds(8).toNanos();
        var result=processes.run(tool,List.of("-hide_banner",command),null,()->{
            if(System.nanoTime()>deadline) throw new VideoStopped();
        },null);
        if(result.exit()!=0) throw new IOException("Video executable check failed");
        return result.stdout();
    }
}
