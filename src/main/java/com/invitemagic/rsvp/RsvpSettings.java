package com.invitemagic.rsvp;
import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name="invitation_rsvp_settings")
public class RsvpSettings {
    @Id @Column(name="invitation_id") private Long invitationId;
    private boolean enabled;
    private Instant deadline;
    @Column(name="max_party_size") private int maxPartySize=5;
    protected RsvpSettings() {}
    public RsvpSettings(Long id) { invitationId=id; }
    public boolean isEnabled() { return enabled; }
    public Instant getDeadline() { return deadline; }
    public int getMaxPartySize() { return maxPartySize; }
    public void configure(boolean enabled,Instant deadline,int max) { this.enabled=enabled; this.deadline=deadline; maxPartySize=max; }
}
