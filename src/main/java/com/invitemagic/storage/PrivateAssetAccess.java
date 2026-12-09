package com.invitemagic.storage;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.billing.ProjectEntitlements;
import com.invitemagic.billing.BillingSettings.Feature;
import com.invitemagic.invitation.InvitationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrivateAssetAccess {
    private final CurrentCustomer current;private final InvitationRepository invitations;
    private final ProjectEntitlements entitlements;
    public PrivateAssetAccess(CurrentCustomer current,InvitationRepository invitations,ProjectEntitlements entitlements) {
        this.current=current;this.invitations=invitations;this.entitlements=entitlements;
    }
    @Transactional(readOnly=true)
    public AssetReference owned(Long id) {
        long owner=current.customerId();
        var invitation=invitations.findByIdAndEventCustomerId(id,owner).orElseThrow(()->current.notFound(id));
        entitlements.requireInvitation(id,owner,Feature.CARD);
        return AssetReference.of(invitation);
    }
}
