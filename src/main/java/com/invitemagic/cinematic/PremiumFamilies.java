package com.invitemagic.cinematic;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Bundled identities for matching artwork. Active card eligibility stays in the database catalog. */
@Component
public final class PremiumFamilies {
    public record Family(String cardCode,String cinematicCode,int cinematicVersion,String category,
                         String art,Map<String,String> names,Map<String,String> description) {}

    private static final Map<String,Family> BY_CARD=load();

    PremiumFamilies(CinematicTemplateRegistry registry) {
        for(var family:BY_CARD.values()) {
            var variant=registry.find(family.cinematicCode(),family.cinematicVersion());
            if(!variant.template().displayNames().equals(family.names()) ||
                    !new ClassPathResource(cardResource(family.cardCode())).exists() ||
                    family.names().keySet().stream().anyMatch(language->
                            !new ClassPathResource(thumbnailResource(family,language)).exists())) {
                throw new IllegalStateException("Invalid premium template family pairing");
            }
        }
    }

    public static Family forCard(String code) { return code==null?null:BY_CARD.get(code); }
    public static String cardResource(String code) {
        var family=forCard(code);
        return family==null?null:"templates/wedding/"+family.art()+".svg";
    }
    public static String thumbnailResource(Family family,String language) {
        return "templates/thumbnails/"+family.art()+"-"+language+".png";
    }

    private static Map<String,Family> load() {
        var mapper=JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        try(var input=new ClassPathResource("templates/premium-families.json").getInputStream()) {
            var entries=List.of(mapper.readValue(input,Family[].class));
            var cards=new LinkedHashMap<String,Family>();
            var cinema=new java.util.HashSet<String>();
            for(var entry:entries) {
                if(!entry.cardCode().matches("[A-Z][A-Z0-9_]{2,39}") ||
                        !entry.art().matches("[a-z][a-z-]{2,31}") ||
                        !entry.names().keySet().equals(java.util.Set.of("en","hi")) ||
                        !entry.description().keySet().equals(entry.names().keySet()) ||
                        cards.putIfAbsent(entry.cardCode(),entry)!=null || !cinema.add(entry.cinematicCode())) {
                    throw new IllegalStateException("Invalid premium family inventory");
                }
            }
            return Map.copyOf(cards);
        } catch(IOException e) { throw new IllegalStateException("Premium family inventory unavailable",e); }
    }
}
