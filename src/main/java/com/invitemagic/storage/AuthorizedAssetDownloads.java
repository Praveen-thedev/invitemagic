package com.invitemagic.storage;

import com.invitemagic.invitation.StoredInvitationFiles;
import com.invitemagic.sharing.InvitationShareService;
import org.springframework.stereotype.Service;

/** Controllers cannot select raw storage keys; authorizers return detached references first. */
@Service
public class AuthorizedAssetDownloads {
    private final PrivateAssetAccess privateAccess;private final InvitationShareService shares;private final StoredInvitationFiles files;
    public AuthorizedAssetDownloads(PrivateAssetAccess privateAccess,InvitationShareService shares,StoredInvitationFiles files){this.privateAccess=privateAccess;this.shares=shares;this.files=files;}
    public AssetDownload privateFile(Long id,boolean pdf){return files.download(privateAccess.owned(id),pdf);}
    public AssetDownload sharedFile(String token,boolean personal,boolean pdf){return files.download(shares.fileReference(token,personal),pdf);}
}
