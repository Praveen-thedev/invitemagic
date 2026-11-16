package com.invitemagic.storage;

import com.invitemagic.invitation.Invitation;

/** Detached authorization result; not an authorization credential and never sent to clients. */
public record AssetReference(Long invitationId,String status,String pngKey,String pdfKey,String pngPath,String pdfPath) {
    public static AssetReference of(Invitation i){return new AssetReference(i.getId(),i.getStatus(),i.getPngKey(),i.getPdfKey(),i.getPngPath(),i.getPdfPath());}
    public String key(boolean pdf){return pdf?pdfKey:pngKey;}
    public String legacy(boolean pdf){return pdf?pdfPath:pngPath;}
}
