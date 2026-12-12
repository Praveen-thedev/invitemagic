package com.invitemagic.billing;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.cinematic.PremiumFamilies;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import static com.invitemagic.billing.BillingSettings.Capability;
import static com.invitemagic.billing.BillingService.problem;

@Service
public class ProjectAccess {
    public record Access(boolean required,List<Capability> capabilities) {}
    private record InvitationScope(boolean required,String project) {}
    private final JdbcTemplate db;
    private final CurrentCustomer current;
    private final BillingSettings settings;

    ProjectAccess(JdbcTemplate db,CurrentCustomer current,BillingSettings settings) {
        this.db=db;
        this.current=current;
        this.settings=settings;
    }

    public boolean newProjectsRequirePayment() { return settings.required(); }
    public static Set<Capability> requirements(String card,boolean video,boolean personal) {
        var required=EnumSet.of(Capability.CARD);
        if(PremiumFamilies.forCard(card)!=null) required.add(Capability.PREMIUM_TEMPLATE);
        if(video) required.add(Capability.VIDEO);
        if(personal) required.add(Capability.PERSONALIZATION);
        return required;
    }

    public Access draft(UUID id) {
        long owner=current.customerId();
        boolean required=db.query("""
                SELECT billing_required FROM invitation_studio_drafts WHERE id=? AND customer_id=? AND status<>'DISCARDED'
                """,(rs,i)->rs.getBoolean(1),id.toString(),owner).stream().findFirst().orElseThrow(BillingService::notFound);
        return new Access(required,required?granted(id.toString()):Arrays.asList(Capability.values()));
    }

    public void requireDraft(UUID id,Set<Capability> needed) {
        if(!draft(id).capabilities().containsAll(needed)) throw paymentRequired();
    }

    public void requireLegacyCard(String code) {
        if(settings.required() && PremiumFamilies.forCard(code)!=null) throw paymentRequired();
    }

    public void requireInvitation(long id,Capability feature) {
        if(!allowsInvitation(id,feature)) throw paymentRequired();
    }

    /** For previously owner-checked invitation IDs or immutable published snapshots. */
    public boolean allowsInvitation(long id,Capability feature) {
        var scope=db.query("SELECT billing_required,billing_project FROM invitations WHERE id=?",
                (rs,i)->new InvitationScope(rs.getBoolean(1),rs.getString(2)),id).stream().findFirst();
        if(scope.isEmpty()) return false;
        if(!scope.get().required()) return true;
        if(scope.get().project()==null) return feature==Capability.CARD;
        return granted(scope.get().project()).contains(feature);
    }

    public void requireTemplateChange(long invitation,String code) {
        if(PremiumFamilies.forCard(code)!=null) requireInvitation(invitation,Capability.PREMIUM_TEMPLATE);
    }

    public void protectInvitation(long id,UUID project,boolean required) {
        if(required) db.update("UPDATE invitations SET billing_required=TRUE,billing_project=? WHERE id=?",
                project==null?null:project.toString(),id);
    }

    private List<Capability> granted(String project) {
        return db.query("""
                SELECT g.capability FROM billing_grants g JOIN billing_orders o ON o.id=g.order_id
                WHERE o.draft_id=? AND o.state='PAID' AND (g.expires_at IS NULL OR g.expires_at>UTC_TIMESTAMP(6))
                ORDER BY g.capability
                """,(rs,i)->Capability.valueOf(rs.getString(1)),project);
    }

    private static org.springframework.web.server.ResponseStatusException paymentRequired() {
        return problem(HttpStatus.PAYMENT_REQUIRED,"This project needs a package with this feature");
    }
}

