package com.invitemagic.rsvp;
import com.invitemagic.invitation.Invitation;
import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name="invitation_rsvps")
public class InvitationRsvp {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="invitation_id") private Invitation invitation;
    @Column(name="guest_name",nullable=false,length=150) private String guestName;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private RsvpResponse response;
    @Column(name="attendee_count",nullable=false) private int attendeeCount;
    @Column(length=1000) private String message;
    @Column(name="submission_key_hash",length=64) private String submissionKeyHash;
    @Column(name="guest_id",unique=true) private Long guestId;
    @Column(name="created_at",nullable=false) private Instant createdAt;
    @Column(name="updated_at",nullable=false) private Instant updatedAt;
    protected InvitationRsvp() {}
    public InvitationRsvp(Invitation invitation,RsvpDtos.Submit request) {
        this.invitation=invitation; guestName=request.guestName().trim(); response=request.response();
        attendeeCount=request.attendeeCount(); message=request.message()==null?null:request.message().trim();
        createdAt=updatedAt=Instant.now();
    }
    public RsvpDtos.Owner view() { return new RsvpDtos.Owner(id,guestName,response,attendeeCount,message,createdAt,updatedAt); }
    public Long getId() { return id; }
    public void setSubmissionKeyHash(String hash) { submissionKeyHash=hash; }
    public void setGuestId(Long id) { guestId=id; }
    public com.invitemagic.rsvp.RsvpResponse getResponse() { return response; }
    public int getAttendeeCount() { return attendeeCount; }
    public void updateGuest(String name,RsvpResponse response,int count) {
        guestName=name; this.response=response; attendeeCount=count; updatedAt=Instant.now();
    }
    public boolean matches(RsvpDtos.Submit request) {
        return guestName.equals(request.guestName().trim()) && response==request.response()
                && attendeeCount==request.attendeeCount()
                && java.util.Objects.equals(message,request.message()==null?null:request.message().trim());
    }
}
