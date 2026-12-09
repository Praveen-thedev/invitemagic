package com.invitemagic.billing;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.cinematic.PremiumFamilies;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static com.invitemagic.billing.BillingSettings.Feature;

@Service
public class ProjectEntitlements {
    public record Access(boolean purchaseRequired, boolean checkoutEnabled, List<Feature> features) {}
    private final BillingSettings settings;
    private final JdbcClient db;
    private final CurrentCustomer customer;

    ProjectEntitlements(BillingSettings settings, JdbcClient db, CurrentCustomer customer) {
        this.settings = settings;
        this.db = db;
        this.customer = customer;
    }

    public void register(UUID draft, long owner) {
        if (settings.available())
            db.sql("INSERT INTO billing_projects(draft_id,customer_id) VALUES (?,?)").params(draft.toString(), owner).update();
    }

    public Access access(UUID draft) {
        long owner = customer.customerId();
        boolean owned = db.sql("SELECT EXISTS(SELECT 1 FROM invitation_studio_drafts WHERE id=? AND customer_id=? AND status <> 'DISCARDED')")
                .params(draft.toString(), owner).query(Boolean.class).single();
        if (!owned) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Invitation draft not found");
        boolean managed = managed(draft, owner);
        return new Access(managed, managed && settings.checkoutEnabled(),
                managed ? grants(draft.toString(), owner) : List.of(Feature.values()));
    }

    boolean managed(UUID draft, long owner) {
        return settings.available() && db.sql("SELECT EXISTS(SELECT 1 FROM billing_projects WHERE draft_id=? AND customer_id=?)")
                .params(draft.toString(), owner).query(Boolean.class).single();
    }

    public void requireDraft(UUID draft, long owner, Set<Feature> required) {
        if (managed(draft, owner) && !grants(draft.toString(), owner).containsAll(required)) throw paymentRequired();
    }

    public void requireInvitation(long id, long owner, Feature capability) {
        if (!invitationPermits(id, owner, capability)) throw paymentRequired();
    }

    public boolean invitationPermits(long id, long owner, Feature capability) {
        if (!settings.available()) return true;
        return db.sql("""
                SELECT EXISTS(SELECT 1 FROM billing_projects p JOIN invitation_studio_drafts d ON d.id=p.draft_id
                    WHERE d.invitation_id=? AND p.customer_id=? AND NOT EXISTS (
                        SELECT 1 FROM billing_orders o JOIN billing_grants g ON o.id=g.order_id
                        WHERE o.draft_id=p.draft_id AND g.capability=?
                        AND (g.expires_at IS NULL OR g.expires_at>UTC_TIMESTAMP(6))))
                """).params(id, owner, capability.name()).query(Boolean.class).single() == false;
    }

    public boolean publishedWebsitePermitted(long id) {
        if (!settings.available()) return true;
        var owner = db.sql("SELECT customer_id FROM invitation_studio_drafts WHERE invitation_id=?")
                .param(id).query(Long.class).optional();
        return owner.isEmpty() || invitationPermits(id, owner.get(), Feature.WEBSITE);
    }

    public void requireExistingGenerationPath() {
        if (settings.available()) throw paymentRequired();
    }

    public void ensureDiscardable(UUID draft, long owner) {
        if (managed(draft, owner) && db.sql("SELECT EXISTS(SELECT 1 FROM billing_orders WHERE draft_id=?)")
                .param(draft.toString()).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This draft has a payment order");
        }
    }

    private List<Feature> grants(String draft, long owner) {
        return db.sql("""
                SELECT capability FROM billing_orders o JOIN billing_grants g ON o.id=g.order_id
                WHERE o.draft_id=? AND o.customer_id=? AND (g.expires_at IS NULL OR g.expires_at>UTC_TIMESTAMP(6))
                """).params(draft, owner).query(String.class).list().stream().map(Feature::valueOf).toList();
    }

    public static Set<Feature> required(String card, boolean video, boolean personalized) {
        var features = EnumSet.of(Feature.CARD);
        if (video) features.add(Feature.VIDEO);
        if (PremiumFamilies.forCard(card) != null) features.add(Feature.PREMIUM);
        if (personalized) features.add(Feature.PERSONALIZE);
        return features;
    }

    private static ResponseStatusException paymentRequired() {
        return new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "A package for this invitation is required");
    }
}
