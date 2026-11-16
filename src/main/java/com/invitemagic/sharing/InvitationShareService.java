package com.invitemagic.sharing;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.invitation.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.Path;
import java.security.*;
import java.time.*;
import java.util.*;
import static com.invitemagic.sharing.ShareDtos.*;

@Service
public class InvitationShareService {
    private final InvitationShareLinkRepository links;
    private final InvitationRepository invitations;
    private final CurrentCustomer current;
    private final StoredInvitationFiles files;
    private final SecureRandom random = new SecureRandom();
    private final com.invitemagic.guest.InvitationGuestRepository guests;
    @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager entityManager;
    public InvitationShareService(InvitationShareLinkRepository links, InvitationRepository invitations,
                                  CurrentCustomer current, StoredInvitationFiles files,com.invitemagic.guest.InvitationGuestRepository guests) {
        this.links=links; this.invitations=invitations; this.current=current; this.files=files; this.guests=guests;
    }
    @Transactional
    public Created create(Long id, CreateRequest request) {
        Invitation invitation = invitations.findOwnedForUpdate(id,current.customerId()).orElseThrow(()->current.notFound(id));
        return issue(invitation,null,request);
    }
    @Transactional
    public Created createGuest(Long id,Long guestId,CreateRequest request) {
        Invitation invitation=invitations.findOwnedForUpdate(id,current.customerId()).orElseThrow(()->current.notFound(id));
        guests.findByIdAndInvitationIdAndDeletedFalse(guestId,id).orElseThrow(InvitationShareService::missing);
        return issue(invitation,guestId,request);
    }
    private Created issue(Invitation invitation,Long guestId,CreateRequest request) {
        Long id=invitation.getId();
        Instant now=Instant.now();
        Instant expiry=request==null?null:request.expiresAt();
        if(expiry!=null && (!expiry.isAfter(now) || expiry.isAfter(now.plus(Duration.ofDays(365)))))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Expiry must be in the next 365 days");
        if(!"GENERATED".equals(invitation.getStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT,"Invitation is not generated");
        files.resolve(invitation,false); files.resolve(invitation,true);
        if((guestId==null?links.countActive(id,now):links.countGuestActive(guestId,now))>=10) throw new ResponseStatusException(HttpStatus.CONFLICT,"Active share link limit reached");
        for(int attempt=0;attempt<3;attempt++) {
            byte[] bytes=new byte[32]; random.nextBytes(bytes);
            String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            String hash=hash(token);
            if(links.existsByTokenHash(hash)) continue;
            InvitationShareLink link=new InvitationShareLink(invitation,hash,now,expiry,current.principal().userId());
            link.setGuestId(guestId); links.saveAndFlush(link);
            return new Created(link.getId(),guestId==null?base(token):guestBase(token)+"/invitation",token,expiry);
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT,"Please retry share creation");
    }
    @Transactional(readOnly=true)
    public List<Metadata> list(Long id) {
        owned(id);
        return links.findByInvitationIdOrderByIdDesc(id).stream().filter(s->s.getGuestId()==null).map(s->new Metadata(s.getId(),s.getCreatedAt(),s.getExpiresAt(),s.getRevokedAt())).toList();
    }
    @Transactional
    public void revoke(Long id,Long linkId) {
        invitations.findOwnedForUpdate(id,current.customerId()).orElseThrow(()->current.notFound(id));
        InvitationShareLink link=links.findByIdAndInvitationId(linkId,id).orElseThrow(InvitationShareService::missing);
        if(link.getGuestId()!=null) throw missing();
        link.revoke(Instant.now());
    }
    private void owned(Long id) {
        invitations.findByIdAndEventCustomerId(id,current.customerId()).orElseThrow(()->current.notFound(id));
    }
    @Transactional(readOnly=true)
    public Guest guest(String token) {
        Invitation i=accessible(token).getInvitation(); var e=i.getEvent();
        String image=available(i,false)?base(token)+"/image":null;
        String pdf=available(i,true)?base(token)+"/pdf":null;
        if(image==null && pdf==null) throw missing();
        return new Guest(e.getBrideName(),e.getGroomName(),e.getWeddingDate(),e.getVenue(),e.getCity(),image,pdf);
    }
    @Transactional(readOnly=true)
    public Path file(String token,boolean pdf) {
        Invitation i=accessible(token).getInvitation();
        try { return files.resolve(i,pdf); }
        catch(ResponseStatusException e) { throw missing(); }
    }
    private boolean available(Invitation invitation,boolean pdf) { try { files.resolve(invitation,pdf); return true; } catch(ResponseStatusException e) { return false; } }
    @Transactional(readOnly=true)
    public com.invitemagic.storage.AssetReference fileReference(String token,boolean personal){return com.invitemagic.storage.AssetReference.of(access(token,personal).getInvitation());}
    @Transactional
    public Invitation invitationForRsvp(String token) {
        InvitationShareLink share=accessible(token);
        Invitation invitation=invitations.findForUpdate(share.getInvitation().getId()).orElseThrow(InvitationShareService::missing);
        // Same lock order as owner revocation/settings; refresh avoids a stale repeatable-read snapshot.
        entityManager.refresh(share,jakarta.persistence.LockModeType.PESSIMISTIC_READ);
        validate(share);
        if(!available(invitation,false) && !available(invitation,true)) throw missing();
        return invitation;
    }
    private InvitationShareLink accessible(String token) {
        return access(token,false);
    }
    private InvitationShareLink access(String token,boolean personalized) {
        if(token==null || !token.matches("[A-Za-z0-9_-]{43}")) throw missing();
        InvitationShareLink s=links.findByTokenHash(hash(token)).orElseThrow(InvitationShareService::missing);
        if((s.getGuestId()!=null)!=personalized) throw missing();
        validate(s);
        if(personalized) guests.findByIdAndInvitationIdAndDeletedFalse(s.getGuestId(),s.getInvitation().getId()).orElseThrow(InvitationShareService::missing);
        return s;
    }
    @Transactional(readOnly=true)
    public InvitationShareLink guestAccess(String token) { return access(token,true); }
    @Transactional
    public InvitationShareLink guestAccessForWrite(String token) {
        InvitationShareLink share=access(token,true);
        Invitation invitation=invitations.findForUpdate(share.getInvitation().getId()).orElseThrow(InvitationShareService::missing);
        entityManager.refresh(share,jakarta.persistence.LockModeType.PESSIMISTIC_READ);
        validate(share);
        var guest=guests.findByIdAndInvitationIdAndDeletedFalse(share.getGuestId(),invitation.getId()).orElseThrow(InvitationShareService::missing);
        entityManager.refresh(guest,jakarta.persistence.LockModeType.PESSIMISTIC_READ);
        if(guest.isDeleted()) throw missing();
        if(!available(invitation,false)&&!available(invitation,true)) throw missing();
        return share;
    }
    @Transactional
    public void revokeGuest(Long id,Long guestId,Long linkId) {
        invitations.findOwnedForUpdate(id,current.customerId()).orElseThrow(()->current.notFound(id));
        guests.findByIdAndInvitationIdAndDeletedFalse(guestId,id).orElseThrow(InvitationShareService::missing);
        InvitationShareLink link=links.findByIdAndInvitationId(linkId,id).orElseThrow(InvitationShareService::missing);
        if(!guestId.equals(link.getGuestId())) throw missing();
        link.revoke(Instant.now());
    }
    @Transactional(readOnly=true)
    public Guest personalizedInvitation(String token) {
        var i=access(token,true).getInvitation(); var e=i.getEvent();
        String image=available(i,false)?guestBase(token)+"/image":null;
        String pdf=available(i,true)?guestBase(token)+"/pdf":null;
        if(image==null&&pdf==null) throw missing();
        return new Guest(e.getBrideName(),e.getGroomName(),e.getWeddingDate(),e.getVenue(),e.getCity(),image,pdf);
    }
    @Transactional(readOnly=true)
    public Path personalizedFile(String token,boolean pdf) {
        var i=access(token,true).getInvitation();
        try { return files.resolve(i,pdf); } catch(ResponseStatusException e) { throw missing(); }
    }
    private static String guestBase(String token) { return "/api/v1/public/guests/"+token; }
    private void validate(InvitationShareLink s) {
        if(s.getRevokedAt()!=null || (s.getExpiresAt()!=null && !s.getExpiresAt().isAfter(Instant.now()))
                || !"GENERATED".equals(s.getInvitation().getStatus())) throw missing();
    }
    static String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(java.nio.charset.StandardCharsets.US_ASCII))); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
    private static String base(String token) { return "/api/v1/public/invitations/"+token; }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND,"Shared invitation not found"); }
}
