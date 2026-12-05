package com.invitemagic.cinematic;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class FfmpegCommands {
    private FfmpegCommands() {}

    static List<String> segment(VideoSnapshot snapshot,VideoTimeline.Segment part,int index,int threads) {
        var tokens=base();
        image(tokens,part.scene());
        if(part.transition()) image(tokens,part.scene()+1);
        String main=motion(snapshot.scenes().get(part.scene()).motion(),part.from(),part.length(),part.framesInScene());
        String graph="[0:v]"+main+(part.transition()?"[a]":"[v]");
        if(part.transition()) {
            String incoming=motion(snapshot.scenes().get(part.scene()+1).motion(),0,part.length(),part.nextFrames());
            graph+=";[1:v]"+incoming+"[b];[a][b]blend=all_expr='A+(B-A)*min(1,T*30/"+part.length()+")':shortest=1[v]";
        }
        tokens.addAll(List.of("-filter_complex",graph,"-map","[v]","-an","-sn","-dn","-map_metadata","-1","-map_chapters","-1",
                "-c:v","libx264","-preset","fast","-crf","22","-pix_fmt","yuv420p","-threads",Integer.toString(threads),
                "-color_primaries","bt709","-color_trc","bt709","-colorspace","bt709","-color_range","tv",
                "-g","60","-keyint_min","30","-bf","0","-r","30","-fps_mode","cfr","-video_track_timescale","30000",
                "-frames:v",Integer.toString(part.length()),"-f","mp4",partFile(index)));
        return List.copyOf(tokens);
    }

    static List<String> mux(VideoTimeline timeline,boolean music,long maximum) {
        var tokens=base();
        tokens.addAll(List.of("-protocol_whitelist","file,pipe","-f","concat","-safe","1","-i","timeline.ffconcat"));
        if(music) tokens.addAll(List.of("-protocol_whitelist","file,pipe","-stream_loop","-1","-i","music.wav"));
        tokens.addAll(List.of("-map","0:v:0","-c:v","copy","-sn","-dn","-map_metadata","-1","-map_chapters","-1"));
        if(music) {
            double seconds=timeline.frames()/30.0;
            String filters="atrim=duration="+decimal(seconds)+",asetpts=PTS-STARTPTS,volume=0.24,"
                    +"afade=t=in:st=0:d=0.35,afade=t=out:st="+decimal(seconds-.6)+":d=0.6";
            tokens.addAll(List.of("-map","1:a:0","-af",filters,"-c:a","aac","-profile:a","aac_low","-ar","48000","-ac","2","-b:a","128k"));
        } else tokens.add("-an");
        tokens.addAll(List.of("-t",decimal(timeline.frames()/30.0),"-video_track_timescale","30000",
                "-movflags","+faststart","-fs",Long.toString(maximum),"-f","mp4",VideoDisk.OUTPUT));
        return List.copyOf(tokens);
    }

    static String concat(VideoTimeline timeline) {
        var result=new StringBuilder("ffconcat version 1.0\n");
        long cumulative=0;
        for(int index=0;index<timeline.segments().size();index++) {
            long previous=micros(cumulative);
            cumulative+=timeline.segments().get(index).length();
            result.append("file '").append(partFile(index)).append("'\nduration ")
                    .append(decimal((micros(cumulative)-previous)/1_000_000.0)).append('\n');
        }
        return result.toString();
    }

    static String frameFile(int index) { return String.format(Locale.ROOT,"frame-%03d.png",index); }
    static String partFile(int index) { return String.format(Locale.ROOT,"part-%03d.mp4",index); }
    private static String decimal(double decimal) { return String.format(Locale.ROOT,"%.6f",decimal); }
    private static long micros(long frames) { return (frames*1_000_000L+15)/30; }

    private static ArrayList<String> base() {
        return new ArrayList<>(List.of("-hide_banner","-loglevel","error","-nostdin","-nostats","-progress","pipe:1",
                "-max_alloc","134217728","-filter_threads","1","-filter_complex_threads","1","-n"));
    }

    private static void image(List<String> tokens,int index) {
        tokens.addAll(List.of("-protocol_whitelist","file,pipe","-f","image2","-pattern_type","none",
                "-framerate","30","-threads","1","-i",frameFile(index)));
    }

    private static String motion(CinematicTemplate.Motion motion,int offset,int length,int total) {
        String fraction="(on+"+offset+")/"+Math.max(1,total-1);
        String zoom=switch(motion) {
            case NONE -> "1";
            case SLOW_ZOOM_IN -> "1+0.034*"+fraction;
            case SLOW_PAN -> "1.034";
        };
        String x=motion==CinematicTemplate.Motion.SLOW_PAN
                ? "(iw-iw/zoom)*(0.25+0.5*"+fraction+")" : "(iw-iw/zoom)/2";
        // zoompan rounds its crop to the chroma grid. Use a 3x 4:4:4 source for subpixel motion at output size.
        String size=motion==CinematicTemplate.Motion.NONE ? "1080:1920" : "3240:5760";
        String format=motion==CinematicTemplate.Motion.NONE ? "yuv420p" : "yuv444p";
        return "scale="+size+":out_color_matrix=bt709:out_range=tv,format="+format+","
                +"zoompan=z='"+zoom+"':x='"+x+"':y='(ih-ih/zoom)/2':d="+length
                +":s=1080x1920:fps=30,format=yuv420p,setsar=1,settb=1/30,setpts=N,"
                +"setparams=range=limited:color_primaries=bt709:color_trc=bt709:colorspace=bt709";
    }
}
