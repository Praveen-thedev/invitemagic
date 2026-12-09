package com.invitemagic.cinematic;

import com.invitemagic.event.ceremony.CeremonyDtos;
import com.invitemagic.event.ceremony.CeremonyType;
import com.invitemagic.invitation.generation.GenerationRequest;
import com.invitemagic.personalization.Personalization;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Draft previews use detached values. Final submission still reads the owned invitation. */
@Service
public class StudioCinema {
    public record Design(String code,int version,String locale,String captionLanguage,String hashtag,String closing,String music,
            Personalization.Design personalization) {}
    private final CinematicTemplateRegistry templates;
    private final SceneResolver resolver;
    private final SceneRenderer renderer;
    private final VideoPlans plans;
    private final VideoProperties limits;
    private final VideoTools tools;
    private final VideoMusic music;
    private final WeddingSnapshotReader snapshots;
    private final VideoAdmission admission;

    StudioCinema(CinematicTemplateRegistry templates,SceneResolver resolver,SceneRenderer renderer,VideoPlans plans,
            VideoProperties limits,VideoTools tools,VideoMusic music,WeddingSnapshotReader snapshots,VideoAdmission admission) {
        this.templates=templates; this.resolver=resolver; this.renderer=renderer; this.plans=plans; this.limits=limits;
        this.tools=tools; this.music=music; this.snapshots=snapshots; this.admission=admission;
    }

    public boolean available() { return tools.available(); }

    public String revision(Design design) {
        return template(design).digest()+":"+music.select(design.music());
    }

    public Object preflight(GenerationRequest card,List<CeremonyDtos.Item> events,Design design,String fingerprint) {
        var template=template(design);
        var plan=resolve(card,events,design,fingerprint,template);
        plans.freeze(template,plan,design.locale(),design.music(),limits.maxSeconds(),design.personalization());
        renderer.validateStudioLayout(plan,design.locale(),design.personalization());
        return plan.storyboard();
    }

    public byte[] still(GenerationRequest card,List<CeremonyDtos.Item> events,Design design,String fingerprint,String key,Personalization.Art art) {
        var template=template(design);
        var scene=resolve(card,events,design,fingerprint,template).scenes().stream()
                .filter(item->item.manifest().sceneKey().equals(key)).findFirst()
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Cinematic scene not found"));
        return renderer.render(template,scene,design.locale(),art);
    }

    public String enqueue(long invitation,String key,Design design,GenerationRequest card,List<CeremonyDtos.Item> events) {
        var options=new StoryboardDtos.Options(design.code(),design.version(),design.locale(),null,
                design.hashtag()!=null,design.captionLanguage(),design.hashtag(),design.closing());
        return admission.submitWithSnapshot(invitation,key,()->{
            var live=snapshots.read(invitation,options,template(design));
            boolean same=Objects.equals(card.bride(),live.bride()) && Objects.equals(card.groom(),live.groom())
                    && Objects.equals(card.date(),live.primaryDate()) && Objects.equals(card.venue(),live.primaryVenue())
                    && Objects.equals(card.city(),live.primaryCity()) && live.ceremonies().size()==events.size();
            if(same) same=IntStream.range(0,events.size()).allMatch(i->sameEvent(events.get(i),live.ceremonies().get(i)));
            if(!same) throw new ResponseStatusException(HttpStatus.CONFLICT,"Wedding details changed after Studio review");
            return new VideoDtos.Submit(options,live.sourceFingerprint(),design.music());
        },design.personalization()).id();
    }

    private static boolean sameEvent(CeremonyDtos.Item draft,WeddingRenderSnapshot.Ceremony live) {
        return draft.ceremonyType().equals(live.type().name()) && draft.title().equals(live.title())
                && draft.ceremonyDate().equals(live.date()) && Objects.equals(draft.startTime(),live.start())
                && Objects.equals(draft.endTime(),live.end()) && Objects.equals(draft.venueName(),live.venue())
                && Objects.equals(draft.city(),live.city());
    }

    private CinematicTemplateRegistry.Registered template(Design design) {
        var template=templates.find(design.code(),design.version());
        if(!template.template().displayNames().containsKey(design.locale()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported cinematic language");
        return template;
    }

    private SceneResolver.Plan resolve(GenerationRequest card,List<CeremonyDtos.Item> events,Design design,
            String fingerprint,CinematicTemplateRegistry.Registered template) {
        var schedule=IntStream.range(0,events.size()).mapToObj(i->{
            var event=events.get(i);
            return new WeddingRenderSnapshot.Ceremony(i+1,CeremonyType.valueOf(event.ceremonyType()),event.title(),
                    event.ceremonyDate(),event.startTime(),event.endTime(),event.venueName(),event.city());
        }).toList();
        return resolver.resolve(template.template(),new WeddingRenderSnapshot(design.code(),design.version(),
                design.locale(),card.bride(),card.groom(),card.date(),card.venue(),card.city(),
                schedule,design.hashtag(),design.closing(),fingerprint));
    }
}
