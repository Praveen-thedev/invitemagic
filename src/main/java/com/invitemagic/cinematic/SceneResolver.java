package com.invitemagic.cinematic;

import com.invitemagic.event.ceremony.CeremonyType;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import org.springframework.stereotype.Component;
import static com.invitemagic.cinematic.CinematicTemplate.*;

@Component
final class SceneResolver {
    record ResolvedScene(StoryboardDtos.SceneManifest manifest, String layoutAssetId,
            SceneDefinition definition, Map<Slot,String> text) {
        ResolvedScene { text = Map.copyOf(text); }
    }
    record Plan(StoryboardDtos.Storyboard storyboard, List<ResolvedScene> scenes) {
        Plan { scenes = List.copyOf(scenes); }
    }

    Plan resolve(CinematicTemplate template, WeddingRenderSnapshot snapshot) {
        if (!template.templateCode().equals(snapshot.templateCode()) || template.templateVersion() != snapshot.templateVersion()) {
            throw new IllegalArgumentException("Storyboard template version does not match its snapshot");
        }
        Locale locale = Locale.forLanguageTag(snapshot.locale());
        var translations = ResourceBundle.getBundle("cinematic_text",locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
        var scenes = new ArrayList<ResolvedScene>();
        var warnings = new LinkedHashSet<String>();
        var opening = template.scene(SceneKind.OPENING);
        add(scenes,warnings,opening,opening.key(),opening.layoutAssetId(),translations.getString("opening"),
                fields(Slot.MONOGRAM,MonogramGenerator.generate(snapshot.bride(),snapshot.groom(),locale),
                        Slot.KICKER,translations.getString("celebration"),Slot.TITLE,translations.getString("opening")));
        var couple = template.scene(SceneKind.COUPLE_REVEAL);
        add(scenes,warnings,couple,couple.key(),couple.layoutAssetId(),translations.getString("couple"),
                fields(Slot.KICKER,translations.getString("together"),Slot.BRIDE,snapshot.bride(),Slot.GROOM,snapshot.groom(),
                        Slot.CONNECTOR,translations.getString("and")));

        var ceremony = template.scene(SceneKind.CEREMONY);
        for (var row : snapshot.ceremonies()) {
            String layout = template.ceremonyLayouts().getOrDefault(row.type(),template.ceremonyLayouts().get(CeremonyType.CUSTOM));
            String time = row.start() == null || row.end() == null ? row.start() : row.start() + " – " + row.end();
            add(scenes,warnings,ceremony,ceremony.key() + "-" + row.id(),layout,row.title(),
                    fields(Slot.KICKER,translations.getString("type." + row.type()),Slot.TITLE,row.title(),
                            Slot.DATE,date(row.date(),locale),Slot.TIME,time,Slot.VENUE,row.venue(),Slot.CITY,row.city()));
        }
        if (snapshot.ceremonies().stream().noneMatch(row -> row.type() == CeremonyType.WEDDING)) {
            var primary = template.scene(SceneKind.PRIMARY_WEDDING);
            add(scenes,warnings,primary,primary.key(),primary.layoutAssetId(),translations.getString("primary"),
                    fields(Slot.KICKER,translations.getString("celebration"),Slot.TITLE,translations.getString("primary"),
                            Slot.DATE,date(snapshot.primaryDate(),locale),Slot.VENUE,snapshot.primaryVenue(),Slot.CITY,snapshot.primaryCity()));
        }

        var closing = template.scene(SceneKind.CLOSING);
        add(scenes,warnings,closing,closing.key(),closing.layoutAssetId(),translations.getString("closing"),
                fields(Slot.KICKER,translations.getString("closing"),Slot.CLOSING,snapshot.closing() == null
                        ? translations.getString("farewell") : snapshot.closing(),Slot.HASHTAG,snapshot.hashtag()));
        var manifests = scenes.stream().map(ResolvedScene::manifest).toList();
        var last = manifests.getLast();
        var storyboard = new StoryboardDtos.Storyboard(template.templateCode(),template.templateVersion(),snapshot.locale(),
                snapshot.sourceFingerprint(),template.canvas(),last.startMs() + last.durationMs(),manifests,List.copyOf(warnings));
        return new Plan(storyboard,scenes);
    }

    private static void add(List<ResolvedScene> scenes, LinkedHashSet<String> warnings, SceneDefinition scene,
            String key, String layout, String title, Map<Slot,String> fields) {
        int start = 0;
        if (!scenes.isEmpty()) {
            var previous = scenes.getLast().manifest();
            start = previous.startMs() + previous.durationMs() - previous.transitionOut().durationMs();
        }
        var content = new java.util.EnumMap<Slot,String>(Slot.class);
        for (var slot : scene.textSlots()) {
            String value = fields.get(slot.slot());
            if (value == null) continue;
            var prepared = com.invitemagic.rendering.CinematicText.prepare(value);
            if (prepared.hasReplacement()) warnings.add("UNSUPPORTED_GLYPHS");
            content.put(slot.slot(),prepared.text());
        }
        scenes.add(new ResolvedScene(new StoryboardDtos.SceneManifest(key,scene.kind(),title,start,scene.durationMs(),
                scene.transitionOut(),scene.motion() == null ? Motion.NONE : scene.motion()), layout, scene, content));
    }

    private static String date(LocalDate date, Locale locale) {
        return date == null ? null : DateTimeFormatter.ofPattern("d MMMM uuuu",locale).format(date);
    }

    private static Map<Slot,String> fields(Object... pairs) {
        var values = new java.util.EnumMap<Slot,String>(Slot.class);
        for (int i = 0; i < pairs.length; i += 2) {
            String value = (String) pairs[i+1];
            if (value != null && !value.isBlank()) values.put((Slot) pairs[i],value);
        }
        return values;
    }
}
