package com.invitemagic.storage;

import com.invitemagic.invitation.Invitation;

public record StorageInvitationSnapshot(Long id,Long customer,Long event,String state,String pngPath,String pdfPath,String pngKey,String pdfKey) {
    public static StorageInvitationSnapshot of(Invitation i){return new StorageInvitationSnapshot(i.getId(),i.getEvent().getCustomer().getId(),i.getEvent().getId(),i.getStatus(),i.getPngPath(),i.getPdfPath(),i.getPngKey(),i.getPdfKey());}
    public AssetReference reference(){return new AssetReference(id,state,pngKey,pdfKey,pngPath,pdfPath);}
}
