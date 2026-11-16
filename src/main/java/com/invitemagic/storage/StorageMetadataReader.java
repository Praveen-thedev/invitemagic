package com.invitemagic.storage;

import com.invitemagic.invitation.InvitationRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
public class StorageMetadataReader {
    private final InvitationRepository invitations;private final AssetStorageProperties policy;
    public StorageMetadataReader(InvitationRepository invitations,AssetStorageProperties policy){this.invitations=invitations;this.policy=policy;}
    @Transactional(readOnly=true)
    public List<StorageInvitationSnapshot> page(long after){return invitations.findByIdGreaterThanOrderByIdAsc(after,PageRequest.of(0,policy.batchSize())).stream().map(StorageInvitationSnapshot::of).toList();}
    @Transactional(readOnly=true)
    public StorageInvitationSnapshot read(Long id){return invitations.findWithDetailsById(id).map(StorageInvitationSnapshot::of).orElseThrow();}
    @Transactional(readOnly=true)
    public long references(String value,boolean key){return key?invitations.countKeyReferences(value):invitations.countLegacyReferences(value);}
}
