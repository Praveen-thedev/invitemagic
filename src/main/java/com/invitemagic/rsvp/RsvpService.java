package com.invitemagic.rsvp;
import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.billing.ProjectAccess;
import static com.invitemagic.billing.BillingSettings.Capability.RSVP;
import com.invitemagic.invitation.*;
import com.invitemagic.sharing.InvitationShareService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;

@Service
public class RsvpService {
    private final InvitationRsvpRepository responses;
    private final RsvpSettingsRepository settings;
    private final InvitationRepository invitations;
    private final CurrentCustomer current;
    private final InvitationShareService shares;
    private final com.invitemagic.guest.InvitationGuestRepository guests;
    private final ProjectAccess access;
    public RsvpService(InvitationRsvpRepository responses,RsvpSettingsRepository settings,InvitationRepository invitations,CurrentCustomer current,InvitationShareService shares,com.invitemagic.guest.InvitationGuestRepository guests,ProjectAccess access) {
        this.responses=responses; this.settings=settings; this.invitations=invitations; this.current=current; this.shares=shares; this.guests=guests;
        this.access=access;
    }
    @Transactional
    public RsvpDtos.Acknowledgement submitGuest(String token,com.invitemagic.guest.GuestDtos.Reply reply) {
        var share=shares.guestAccessForWrite(token); var invitation=share.getInvitation();
        if(!access.allowsInvitation(invitation.getId(),RSVP)) throw new ResponseStatusException(HttpStatus.CONFLICT,"RSVP submissions are closed");
        var guest=guests.findByIdAndInvitationIdAndDeletedFalse(share.getGuestId(),invitation.getId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Shared invitation not found"));
        var config=settings.findById(invitation.getId()).orElseGet(()->new RsvpSettings(invitation.getId()));
        if(!config.isEnabled() || (config.getDeadline()!=null&&!config.getDeadline().isAfter(Instant.now())))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"RSVP submissions are closed");
        int count=reply.attendeeCount();
        if(reply.response()==RsvpResponse.ATTENDING?count<1||count>Math.min(guest.getInvitedSeats(),config.getMaxPartySize()):count!=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid attendee count for response");
        var row=responses.findByGuestId(guest.getId()).orElseGet(()->{
            var created=new InvitationRsvp(invitation,new RsvpDtos.Submit(guest.getGuestName(),reply.response(),count,null));
            created.setGuestId(guest.getId()); return created;
        });
        row.updateGuest(guest.getGuestName(),reply.response(),count);
        responses.saveAndFlush(row); return new RsvpDtos.Acknowledgement(row.getId());
    }
    @Transactional
    public RsvpDtos.Acknowledgement submit(String token,String key,RsvpDtos.Submit request) {
        try {
            if(key==null || !java.util.UUID.fromString(key).toString().equalsIgnoreCase(key)) throw new IllegalArgumentException();
        } catch(IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Idempotency-Key must be a UUID");
        }
        Invitation invitation=shares.invitationForRsvp(token);
        if(!access.allowsInvitation(invitation.getId(),RSVP)) throw new ResponseStatusException(HttpStatus.CONFLICT,"RSVP submissions are closed");
        String hash;
        try { hash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(key.toLowerCase(java.util.Locale.ROOT).getBytes(java.nio.charset.StandardCharsets.US_ASCII))); }
        catch(java.security.NoSuchAlgorithmException e) { throw new IllegalStateException("Hash unavailable"); }
        var previous=responses.findByInvitationIdAndSubmissionKeyHash(invitation.getId(),hash);
        if(previous.isPresent()) {
            if(!previous.get().matches(request)) throw new ResponseStatusException(HttpStatus.CONFLICT,"Submission key was already used for different RSVP data");
            return new RsvpDtos.Acknowledgement(previous.get().getId());
        }
        RsvpSettings config=settings.findById(invitation.getId()).orElseGet(()->new RsvpSettings(invitation.getId()));
        if(!config.isEnabled() || (config.getDeadline()!=null && !config.getDeadline().isAfter(Instant.now())))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"RSVP submissions are closed");
        int count=request.attendeeCount();
        if(request.response()==RsvpResponse.ATTENDING ? count<1 || count>config.getMaxPartySize() : count!=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid attendee count for response");
        InvitationRsvp response=new InvitationRsvp(invitation,request);
        response.setSubmissionKeyHash(hash);
        return new RsvpDtos.Acknowledgement(responses.saveAndFlush(response).getId());
    }
    private void owned(Long id) { invitations.findByIdAndEventCustomerId(id,current.customerId()).orElseThrow(()->current.notFound(id)); }
    @Transactional(readOnly=true)
    public Page<RsvpDtos.Owner> list(Long id,Pageable page) { owned(id); return responses.findByInvitationId(id,page).map(InvitationRsvp::view); }
    @Transactional(readOnly=true)
    public RsvpDtos.Summary summary(Long id) {
        owned(id); long attending=0,declined=0,maybe=0,attendees=0;
        for(var c:responses.counts(id)) switch(c.getResponse()) {
            case ATTENDING -> { attending=c.getResponses(); attendees=c.getAttendees(); }
            case DECLINED -> declined=c.getResponses();
            case MAYBE -> maybe=c.getResponses();
        }
        return new RsvpDtos.Summary(id,attending+declined+maybe,attending,declined,maybe,attendees);
    }
    @Transactional
    public RsvpDtos.Settings configure(Long id,RsvpDtos.Settings request) {
        invitations.findOwnedForUpdate(id,current.customerId()).orElseThrow(()->current.notFound(id));
        if(request.enabled()) access.requireInvitation(id,RSVP);
        RsvpSettings config=settings.findById(id).orElseGet(()->new RsvpSettings(id));
        config.configure(request.enabled(),request.deadline(),request.maxPartySize()); settings.save(config);
        return request;
    }
}
