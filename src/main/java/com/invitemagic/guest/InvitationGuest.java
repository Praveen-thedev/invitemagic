package com.invitemagic.guest;

import com.invitemagic.invitation.Invitation;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.Locale;

@Entity @Table(name="invitation_guests")
public class InvitationGuest {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="invitation_id") private Invitation invitation;
    @Column(name="guest_name",nullable=false,length=150) private String guestName;
    @Column(length=190) private String email;
    @Column(name="phone_number",length=20) private String phoneNumber;
    @Column(name="household_name",length=150) private String householdName;
    @Column(name="invited_seats",nullable=false) private int invitedSeats=1;
    private boolean deleted;
    @Column(name="created_at",nullable=false) private Instant createdAt;
    @Column(name="updated_at",nullable=false) private Instant updatedAt;
    @Version private long version;
    protected InvitationGuest() {}
    public InvitationGuest(Invitation invitation,GuestDtos.Create request) {
        this.invitation=invitation; guestName=request.guestName().trim(); email=clean(request.email());
        if(email!=null) email=email.toLowerCase(Locale.ROOT);
        phoneNumber=clean(request.phoneNumber()); householdName=clean(request.householdName());
        invitedSeats=request.invitedSeats()==null?1:request.invitedSeats(); createdAt=updatedAt=Instant.now();
    }
    public void patch(GuestDtos.Patch request) {
        if(request.guestName()!=null) guestName=request.guestName().trim();
        if(request.email()!=null) { email=clean(request.email()); if(email!=null) email=email.toLowerCase(Locale.ROOT); }
        if(request.phoneNumber()!=null) phoneNumber=clean(request.phoneNumber());
        if(request.householdName()!=null) householdName=clean(request.householdName());
        if(request.invitedSeats()!=null) invitedSeats=request.invitedSeats();
        updatedAt=Instant.now();
    }
    public void delete() { deleted=true; updatedAt=Instant.now(); }
    private static String clean(String s) { return s==null||s.isBlank()?null:s.trim(); }
    public Long getId(){return id;} public Invitation getInvitation(){return invitation;}
    public String getGuestName(){return guestName;} public String getEmail(){return email;}
    public String getPhoneNumber(){return phoneNumber;} public String getHouseholdName(){return householdName;}
    public int getInvitedSeats(){return invitedSeats;} public boolean isDeleted(){return deleted;}
    public Instant getCreatedAt(){return createdAt;} public Instant getUpdatedAt(){return updatedAt;}
    public long getVersion(){return version;}
}
