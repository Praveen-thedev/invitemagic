package com.invitemagic.storage;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.invitation.InvitationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrivateAssetAccess {
    private final CurrentCustomer current;private final InvitationRepository invitations;
    public PrivateAssetAccess(CurrentCustomer current,InvitationRepository invitations){this.current=current;this.invitations=invitations;}
    @Transactional(readOnly=true)
    public AssetReference owned(Long id){return invitations.findByIdAndEventCustomerId(id,current.customerId()).map(AssetReference::of).orElseThrow(()->current.notFound(id));}
}
