package com.invitemagic.rsvp;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.domain.*;
import java.util.List;

public interface InvitationRsvpRepository extends JpaRepository<InvitationRsvp,Long> {
    Page<InvitationRsvp> findByInvitationId(Long id,Pageable pageable);
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_READ)
    java.util.Optional<InvitationRsvp> findByInvitationIdAndSubmissionKeyHash(Long id,String hash);
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_READ)
    java.util.Optional<InvitationRsvp> findByGuestId(Long id);
    interface Counts { RsvpResponse getResponse(); long getResponses(); long getAttendees(); }
    @Query("select r.response as response,count(r) as responses,sum(r.attendeeCount) as attendees from InvitationRsvp r where r.invitation.id=:id and (r.guestId is null or exists(select g.id from InvitationGuest g where g.id=r.guestId and g.deleted=false)) group by r.response")
    List<Counts> counts(Long id);
}
