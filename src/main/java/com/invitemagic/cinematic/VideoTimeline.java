package com.invitemagic.cinematic;

import java.util.ArrayList;
import java.util.List;

record VideoTimeline(List<Segment> segments, int frames) {
    static final int FPS = 30;
    VideoTimeline { segments = List.copyOf(segments); }

    // Segments consist of the unshared body and, when present, the next overlap.
    record Segment(int scene, int from, int length, int framesInScene, int nextFrames) {
        boolean transition() { return nextFrames>0; }
    }

    static VideoTimeline of(VideoSnapshot source, int maxSeconds) {
        var scenes = source.scenes();
        if (scenes.isEmpty() || scenes.size()>34) invalid();
        int[] counts = scenes.stream().mapToInt(scene->frames(scene.durationMs())).toArray();
        int[] overlaps = scenes.stream().mapToInt(scene->scene.overlapMs()==0 ? 0 : Math.max(1,frames(scene.overlapMs()))).toArray();
        var segments = new ArrayList<Segment>();
        int total=0;
        int incoming=0;
        for(int index=0; index<counts.length; index++) {
            int duration=counts[index], outgoing=overlaps[index];
            if (scenes.get(index).durationMs()<=0 || scenes.get(index).durationMs()>15000
                    || scenes.get(index).overlapMs()<0 || scenes.get(index).overlapMs()>750
                    || duration<=0 || incoming+outgoing>=duration
                    || (outgoing>0 && (index==counts.length-1 || outgoing>=counts[index+1]))) {
                invalid();
            }
            int body=duration-incoming-outgoing;
            segments.add(new Segment(index,incoming,body,duration,0));
            if(outgoing>0) segments.add(new Segment(index,duration-outgoing,outgoing,duration,counts[index+1]));
            total+=duration-outgoing;
            incoming=outgoing;
        }
        if (total>maxSeconds*FPS) throw VideoFailure.permanent(VideoDtos.Failure.RESOURCE_LIMIT);
        return new VideoTimeline(segments,total);
    }

    static int frames(int milliseconds) {
        return (int)((milliseconds*30L+500)/1000);
    }

    int durationMs() { return Math.toIntExact((frames*1000L+FPS/2)/FPS); }

    private static void invalid() { throw VideoFailure.permanent(VideoDtos.Failure.SNAPSHOT_INVALID); }
}
