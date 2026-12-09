package com.invitemagic.template;

import com.invitemagic.cinematic.PremiumFamilies;
import com.invitemagic.rendering.SvgTemplateRenderer;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

@Component
public class TemplateCatalogResources {
    private final SvgTemplateRenderer renderer;
    private final PremiumFamilies families;

    public TemplateCatalogResources(SvgTemplateRenderer renderer, PremiumFamilies families) {
        this.renderer = renderer;
        this.families = families;
    }

    public List<String> problems(String code) {
        var familyProblems = families.problems().get(code);
        if (familyProblems != null) return familyProblems;
        return renderer.resourceProblem(code).stream().toList();
    }

    public static Set<String> expectedCodes() {
        var codes = new TreeSet<>(SvgTemplateRenderer.legacyCatalogCodes());
        for (String premiumCode : PremiumFamilies.cardCodes()) {
            if (!codes.add(premiumCode)) throw new IllegalStateException("Duplicate bundled card code " + premiumCode);
        }
        return Set.copyOf(codes);
    }

    /** Runs the release's real resource checks without starting Spring or opening a database connection. */
    public static void verifyBundled() {
        var families = PremiumFamilies.inspectBundled();
        var resources = new TemplateCatalogResources(new SvgTemplateRenderer(), families);
        Map<String, List<String>> problems = new TreeMap<>(families.problems());
        for (String code : expectedCodes()) {
            var assetProblems = resources.problems(code);
            if (!assetProblems.isEmpty()) problems.put(code, assetProblems);
        }
        if (!problems.isEmpty()) throw new IllegalStateException("Catalog resource verification failed " + problems);
    }
}
