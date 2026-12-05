package com.invitemagic.cinematic;

import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class VideoController {
    private static final String VIDEOS="/invitations/{id}/cinematic/videos";
    private final VideoAdmission admission;
    private final VideoMusic music;
    private final VideoContent content;

    VideoController(VideoAdmission admission,VideoMusic music,VideoContent content) {
        this.admission=admission;this.music=music;this.content=content;
    }

    @GetMapping("/cinematic/music")
    List<VideoDtos.Music> music() { return music.catalog(); }

    @PostMapping(path=VIDEOS,consumes=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<VideoDtos.Job> submit(@PathVariable long id,@RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody VideoDtos.Submit body) {
        var job=admission.submit(id,key,body);
        return ResponseEntity.accepted().location(URI.create("/api/v1/invitations/"+id+"/cinematic/videos/"+job.id())).body(job);
    }

    @GetMapping(VIDEOS)
    VideoDtos.History history(@PathVariable long id,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="10") int size) { return admission.history(id,page,size); }

    @GetMapping(VIDEOS+"/{job}")
    VideoDtos.Job get(@PathVariable long id,@PathVariable String job) { return admission.get(id,job); }

    @PostMapping(VIDEOS+"/{job}/cancel")
    VideoDtos.Job cancel(@PathVariable long id,@PathVariable String job) { return admission.cancel(id,job); }

    @RequestMapping(path=VIDEOS+"/{job}/content",method={RequestMethod.GET,RequestMethod.HEAD})
    void content(@PathVariable long id,@PathVariable String job,HttpServletRequest request,HttpServletResponse response)
            throws IOException {
        content.serve(admission.content(id,job),request,response,false);
    }

    @RequestMapping(path=VIDEOS+"/{job}/download",method={RequestMethod.GET,RequestMethod.HEAD})
    void download(@PathVariable long id,@PathVariable String job,HttpServletRequest request,HttpServletResponse response)
            throws IOException {
        content.serve(admission.content(id,job),request,response,true);
    }
}
