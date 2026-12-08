package com.invitemagic.microsite;

import com.invitemagic.cinematic.PublishedVideos;
import com.invitemagic.invitation.StoredInvitationFiles;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;
import static com.invitemagic.microsite.MicrositeModels.*;

@RestController
class MicrositeController {
    private static final String OWNER = "/api/v1/invitations/{id}/microsite";
    private static final String PUBLIC = "/api/v1/public/weddings/{slug}";
    private static final int BODY_LIMIT = 64 * 1024;
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(MicrositeController.class);
    private static final JsonMapper INPUT = JsonMapper.builder(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS).build();
    private final MicrositeService site;
    private final StoredInvitationFiles cards;
    private final PublishedVideos videos;

    MicrositeController(MicrositeService site, StoredInvitationFiles cards, PublishedVideos videos) {
        this.site = site; this.cards = cards; this.videos = videos;
    }

    @GetMapping(OWNER) State state(@PathVariable long id) { return site.state(id); }

    @PutMapping(path = OWNER, consumes = MediaType.APPLICATION_JSON_VALUE)
    State save(@PathVariable long id, HttpServletRequest request) throws IOException { return site.save(id, read(request, Save.class)); }

    @PostMapping(OWNER + "/preview") Preview preview(@PathVariable long id) { return site.preview(id); }

    @PostMapping(path = OWNER + "/publish", consumes = MediaType.APPLICATION_JSON_VALUE)
    PublishResult publish(@PathVariable long id, @RequestHeader("Idempotency-Key") String key, HttpServletRequest request) throws IOException {
        Publish command = read(request, Publish.class);
        site.verifyBeforePublish(id, command, key);
        return site.publish(id, command, key);
    }

    @PostMapping(path = OWNER + "/unpublish", consumes = MediaType.APPLICATION_JSON_VALUE)
    State unpublish(@PathVariable long id, HttpServletRequest request) throws IOException { return site.unpublish(id, read(request, Revoke.class)); }

    @GetMapping(PUBLIC) Published publicSite(@PathVariable String slug) { return site.published(slug); }

    @GetMapping(PUBLIC + "/guest")
    GuestEligibility guest(@PathVariable String slug, @RequestHeader(value = "X-Wedding-Guest", required = false) String token) {
        return site.eligibility(slug, token);
    }

    @GetMapping(value = "/w/{slug}", produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<String> page(@PathVariable String slug) throws IOException {
        String html = new ClassPathResource("static/index.html").getContentAsString(java.nio.charset.StandardCharsets.UTF_8)
                .replace("<head>", "<head><meta name=\"robots\" content=\"noindex, nofollow\">");
        return ResponseEntity.status(site.isPublic(slug) ? HttpStatus.OK : HttpStatus.NOT_FOUND).contentType(MediaType.TEXT_HTML).body(html);
    }

    @GetMapping(value = "/api/v1/public/wedding-fonts/v1/{font}.ttf", produces = "font/ttf")
    ResponseEntity<ClassPathResource> font(@PathVariable String font) {
        String file = switch (font) {
            case "lora" -> "Lora-Variable.ttf";
            case "devanagari" -> "NotoSansDevanagari-Regular.ttf";
            default -> throw missing();
        };
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(30)).cachePublic())
                .body(new ClassPathResource("fonts/" + file));
    }

    @RequestMapping(path = PUBLIC + "/assets/{kind}", method = {RequestMethod.GET, RequestMethod.HEAD})
    void asset(@PathVariable String slug, @PathVariable String kind, @RequestParam(required = false) String revision,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        serve(site.media(slug, revision, kind), kind, request, response);
    }

    @RequestMapping(path = OWNER + "/preview/assets/{kind}", method = {RequestMethod.GET, RequestMethod.HEAD})
    void privateAsset(@PathVariable long id, @PathVariable String kind, @RequestParam(required = false) String revision,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        serve(site.previewMedia(id, revision, kind), kind, request, response);
    }

    private void serve(MicrositeService.Media media, String kind, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        try {
            if (kind.equals("video")) {
                videos.serve(media.invitation(), media.customer(), media.videoJob(), media.digest(), request, response);
                return;
            }
            boolean pdf = kind.equals("pdf");
            var card = cards.download(media.card(), pdf);
            try (var stream = card.resource().getInputStream()) {
                response.setContentType(pdf ? "application/pdf" : "image/png");
                response.setContentLengthLong(card.length());
                response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                        (pdf ? "attachment" : "inline") + "; filename=\"wedding-invitation." + kind + "\"");
                if (!request.getMethod().equals("HEAD")) stream.transferTo(response.getOutputStream());
            }
        } catch (ResponseStatusException e) {
            if (e.getStatusCode().value() != 404) throw e;
            LOG.warn("event=wedding_website_approved_media_missing");
            throw missing();
        }
    }

    private static <T> T read(HttpServletRequest request, Class<T> type) throws IOException {
        if (request.getContentLengthLong() > BODY_LIMIT) throw invalid();
        byte[] body = request.getInputStream().readNBytes(BODY_LIMIT + 1);
        if (body.length > BODY_LIMIT) throw invalid();
        try {
            T value = INPUT.readValue(body, type);
            if (value == null) throw invalid();
            return value;
        } catch (JacksonException e) { throw invalid(); }
    }
}
