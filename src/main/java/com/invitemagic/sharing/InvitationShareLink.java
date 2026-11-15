package com.invitemagic.sharing;

import com.invitemagic.invitation.Invitation;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name="invitation_share_links")
public class InvitationShareLink {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="invitation_id") private Invitation invitation;
    @Column(name="token_hash", nullable=false, unique=true, length=64) private String tokenHash;
    @Column(name="created_at", nullable=false) private Instant createdAt;
    @Column(name="expires_at") private Instant expiresAt;
    @Column(name="revoked_at") private Instant revokedAt;
    @Column(name="created_by_user_id", nullable=false) private Long createdByUserId;
    @Column(name="guest_id") private Long guestId;
    protected InvitationShareLink() {}
    public InvitationShareLink(Invitation invitation, String hash, Instant now, Instant expiry, Long actor) {
        this.invitation=invitation; tokenHash=hash; createdAt=now; expiresAt=expiry; createdByUserId=actor;
    }
    public Long getId() { return id; }
    public Long getGuestId() { return guestId; }
    public void setGuestId(Long id) { guestId=id; }
    public Invitation getInvitation() { return invitation; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public void revoke(Instant now) { if(revokedAt==null) revokedAt=now; }
}
