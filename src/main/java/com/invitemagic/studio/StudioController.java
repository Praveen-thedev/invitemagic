package com.invitemagic.studio;

import com.invitemagic.cinematic.StudioCinema;
import com.invitemagic.cinematic.PremiumFamilies;
import com.invitemagic.personalization.CouplePhotoCodec;
import com.invitemagic.personalization.CouplePhotos;
import com.invitemagic.personalization.Personalization;
import com.invitemagic.validation.PlainText;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static com.invitemagic.studio.StudioDraft.*;
import static com.invitemagic.studio.StudioDraftStore.problem;

@RestController
@RequestMapping("/api/v1/studio/drafts")
class StudioController {
    private static final int LIMIT=96*1024;
    private final StudioDraftStore drafts;
    private final StudioPreview preview;
    private final StudioFinalization finalization;
    private final StudioCinema cinema;
    private final Validator validator;
    private final CouplePhotos photos;
    private final CouplePhotoCodec photoCodec;
    private final PremiumFamilies families;
    private final JsonMapper strict=JsonMapper.builder(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(8).maxStringLength(6500).build()).build())
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).build();

    StudioController(StudioDraftStore drafts,StudioPreview preview,StudioFinalization finalization,StudioCinema cinema,
            Validator validator,CouplePhotos photos,CouplePhotoCodec photoCodec,PremiumFamilies families) {
        this.drafts=drafts; this.preview=preview; this.finalization=finalization; this.cinema=cinema; this.validator=validator;
        this.photos=photos;this.photoCodec=photoCodec;
        this.families=families;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    View create() { return drafts.create(); }

    @GetMapping
    Page list(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return drafts.list(page,size); }

    @GetMapping("/capabilities")
    Map<String,Object> capabilities() { return Map.of("formats",java.util.List.of("CARD","BOTH"),"rendererAvailable",cinema.available(),
            "personalization",families.availableCapabilities()); }

    @GetMapping("/{id}/photos")
    java.util.List<CouplePhotos.View> photos(@PathVariable UUID id) { return photos.list(id); }

    @PostMapping(path="/{id}/photos",consumes=MediaType.APPLICATION_OCTET_STREAM_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    CouplePhotos.View upload(@PathVariable UUID id,@RequestHeader("Idempotency-Key") UUID key,
            @RequestHeader(value="X-Photo-Consent",required=false) String consent,HttpServletRequest request) throws IOException {
        var row=drafts.read(id,false).view();
        if(row.status()!=State.DRAFT) throw StudioDraftStore.stale();
        if(!"true".equals(consent)) throw problem(HttpStatus.BAD_REQUEST,"Confirm permission to use this photograph");
        var payload=row.payload();
        if(families.availableCapabilities().stream().noneMatch(capability->capability.photo() && capability.card().equals(payload.cardTemplate())
                && (!payload.video() || (capability.video().equals(payload.videoTemplate()) && java.util.Objects.equals(capability.videoVersion(),payload.videoVersion())))))
            throw Personalization.invalid();
        return photos.upload(id,key,photoCodec.normalize(request.getInputStream(),request.getContentLengthLong()));
    }

    @GetMapping("/{id}/photos/{photo}")
    ResponseEntity<byte[]> photo(@PathVariable UUID id,@PathVariable UUID photo) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(org.springframework.http.CacheControl.noStore())
                .header("X-Content-Type-Options","nosniff").body(photos.ownedBytes(id,photo));
    }

    @DeleteMapping("/{id}/photos/{photo}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deletePhoto(@PathVariable UUID id,@PathVariable UUID photo) { photos.remove(id,photo); }

    @GetMapping("/{id}")
    View get(@PathVariable UUID id) { return drafts.read(id,false).view(); }

    @GetMapping("/{id}/operation")
    View operation(@PathVariable UUID id) { return get(id); }

    @PutMapping(path="/{id}",consumes=MediaType.APPLICATION_JSON_VALUE)
    View save(@PathVariable UUID id,HttpServletRequest input) throws IOException {
        var value=body(input,Save.class);
        preview.validateEditable(value.payload());
        return drafts.save(id,value);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void discard(@PathVariable UUID id,@RequestParam long revision) { drafts.discard(id,revision); }

    @PostMapping(path="/{id}/preview",consumes=MediaType.APPLICATION_JSON_VALUE)
    StudioPreview.Reviewed review(@PathVariable UUID id,HttpServletRequest input) throws IOException {
        return preview.review(id,body(input,Revision.class).revision());
    }

    @PostMapping(path="/{id}/preview/caption",consumes=MediaType.APPLICATION_JSON_VALUE)
    StudioPreview.Caption caption(@PathVariable UUID id,HttpServletRequest input) throws IOException {
        return preview.caption(id,body(input,Revision.class).revision());
    }

    @GetMapping("/{id}/preview/card")
    ResponseEntity<byte[]> card(@PathVariable UUID id,@RequestParam String fingerprint) {
        return image(id,null,fingerprint);
    }

    @GetMapping("/{id}/preview/scenes/{scene}")
    ResponseEntity<byte[]> scene(@PathVariable UUID id,@PathVariable String scene,@RequestParam String fingerprint) {
        return image(id,scene,fingerprint);
    }

    @PostMapping(path="/{id}/finalize",consumes=MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    View submit(@PathVariable UUID id,@RequestHeader("Idempotency-Key") UUID key,HttpServletRequest input) throws IOException {
        return finalization.submit(id,body(input,Submit.class),key);
    }

    @PostMapping("/{id}/operation")
    @ResponseStatus(HttpStatus.ACCEPTED)
    View resume(@PathVariable UUID id) { return finalization.resume(id); }

    private ResponseEntity<byte[]> image(UUID id,String scene,String fingerprint) {
        if(!fingerprint.matches("[a-f0-9]{64}")) throw problem(HttpStatus.BAD_REQUEST,"Invalid draft preview reference");
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).header("X-Content-Type-Options","nosniff")
                .header("Referrer-Policy","no-referrer").body(preview.image(id,scene,fingerprint));
    }

    private <T> T body(HttpServletRequest input,Class<T> type) throws IOException {
        if(input.getContentLengthLong()>LIMIT) throw problem(HttpStatus.BAD_REQUEST,"Studio request exceeds 96 KiB");
        byte[] bytes=input.getInputStream().readNBytes(LIMIT+1);
        if(bytes.length>LIMIT) throw problem(HttpStatus.BAD_REQUEST,"Studio request exceeds 96 KiB");
        try {
            JsonNode tree=strict.readTree(bytes);
            if(tree==null || !tree.isObject()) throw problem(HttpStatus.BAD_REQUEST,"Studio request body is required");
            checkText(tree);
            T value=strict.treeToValue(tree,type);
            if(value==null) throw problem(HttpStatus.BAD_REQUEST,"Studio request body is required");
            var invalid=validator.validate(value);
            if(!invalid.isEmpty()) throw problem(HttpStatus.BAD_REQUEST,"Invalid studio field: "+
                    invalid.stream().map(problem->problem.getPropertyPath().toString()).sorted().findFirst().orElseThrow());
            return value;
        } catch(JacksonException e) { throw problem(HttpStatus.BAD_REQUEST,"Invalid studio request"); }
    }

    private static void checkText(JsonNode node) {
        if(node.isString() && PlainText.hasUnsupportedControl(node.asString().replace("\r\n","\n").replace('\r','\n')))
            throw problem(HttpStatus.BAD_REQUEST,"Draft text contains invalid characters");
        if(node.isObject() || node.isArray()) node.forEach(StudioController::checkText);
    }
}
