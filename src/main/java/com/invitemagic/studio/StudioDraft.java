package com.invitemagic.studio;

import com.invitemagic.event.ceremony.CeremonyDtos;
import com.invitemagic.event.ceremony.CeremonyType;
import com.invitemagic.invitation.dto.CreateInvitationRequest;
import com.invitemagic.personalization.Personalization.Settings;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class StudioDraft {
    private StudioDraft() {}

    enum Format { CARD, VIDEO, BOTH }
    enum State { DRAFT, SUBMITTING, SUBMITTED, DISCARDED }
    static final String STEP_PATTERN = "design|couple|events|personalize|review";

    public record Event(@NotNull UUID id, @NotNull CeremonyType type, @Size(max=150) String title,
            LocalDate date, @Pattern(regexp="\\d{2}:\\d{2}") String start, @Pattern(regexp="\\d{2}:\\d{2}") String end,
            @Size(max=255) String venue, @Size(max=150) String city) {
        public CeremonyDtos.Write write(long version) {
            return new CeremonyDtos.Write(version,null,type.name(),title,date==null?null:date.toString(),
                    start,end,venue,null,city,null,null,null,null);
        }
    }

    public record Payload(@NotNull Format format,
            @Pattern(regexp="[A-Z][A-Z0-9_]{1,49}") String cardTemplate,
            @Pattern(regexp="[A-Z][A-Z0-9_]{1,49}") String videoTemplate, @Positive Integer videoVersion,
            @Size(max=150) String bride, @Size(max=150) String groom, LocalDate date,
            @Size(max=300) String venue, @Size(max=100) String city,
            @NotNull @Pattern(regexp="en|hi") String cardLanguage,
            @NotNull @Pattern(regexp="en|hi") String sceneLanguage,
            @NotNull @Size(max=30) List<@NotNull @Valid Event> events,
            @NotNull @Pattern(regexp="en|hi|hi-Latn") String captionLanguage,
            @NotNull @Pattern(regexp="[A-Z_]{1,24}") String tone,
            @Size(max=6000) String caption, @Size(max=161) String hashtag, boolean includeHashtag,
            @Size(max=300) String closing, @Pattern(regexp="[A-Z][A-Z0-9_]{2,39}") String music,
            @JsonInclude(JsonInclude.Include.NON_NULL) Settings personalization) {
        public Payload(Format format,String cardTemplate,String videoTemplate,Integer videoVersion,String bride,String groom,
                LocalDate date,String venue,String city,String cardLanguage,String sceneLanguage,List<Event> events,
                String captionLanguage,String tone,String caption,String hashtag,boolean includeHashtag,String closing,String music) {
            this(format,cardTemplate,videoTemplate,videoVersion,bride,groom,date,venue,city,cardLanguage,sceneLanguage,events,
                    captionLanguage,tone,caption,hashtag,includeHashtag,closing,music,null);
        }
        static Payload empty() {
            return new Payload(Format.CARD,null,null,null,null,null,null,null,null,
                    "en","en",List.of(),"en","SIMPLE",null,null,false,null,null);
        }
        boolean video() { return format==Format.BOTH; }
        CreateInvitationRequest card() {
            return new CreateInvitationRequest(null,null,bride,groom,date,venue,city,cardTemplate,cardLanguage);
        }
    }

    record Save(@NotNull @PositiveOrZero Long revision, @NotNull @Pattern(regexp=STEP_PATTERN) String step,
                @NotNull @Valid Payload payload) {}
    record Revision(@NotNull @PositiveOrZero Long revision) {}
    record Submit(@NotNull @PositiveOrZero Long revision,
                  @NotNull @Pattern(regexp="[a-f0-9]{64}") String fingerprint) {}
    record View(UUID id, long revision, String step, State status, Payload payload, String fingerprint,
                Long invitationId, String videoJobId, Instant updatedAt) {}
    record Summary(UUID id, String step, State status, Format format, Long invitationId, Instant updatedAt) {}
    record Page(List<Summary> drafts, boolean hasMore) {}
}
