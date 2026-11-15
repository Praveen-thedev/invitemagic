package com.invitemagic.guest;

import com.invitemagic.rsvp.RsvpResponse;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.domain.*;
import java.util.*;

public interface InvitationGuestRepository extends JpaRepository<InvitationGuest,Long> {
    Optional<InvitationGuest> findByIdAndInvitationIdAndDeletedFalse(Long id,Long invitationId);
    interface Row { InvitationGuest getGuest(); RsvpResponse getResponse(); Integer getAttendingCount(); }
    @Query(value="select g as guest,r.response as response,r.attendeeCount as attendingCount from InvitationGuest g left join InvitationRsvp r on r.guestId=g.id where g.invitation.id=:id and g.deleted=false and (:search='' or locate(lower(:search),lower(g.guestName))>0 or locate(lower(:search),lower(coalesce(g.email,'')))>0 or locate(:search,coalesce(g.phoneNumber,''))>0) and (:status='ALL' or (:status='PENDING' and r.id is null) or cast(r.response as string)=:status)",
           countQuery="select count(g) from InvitationGuest g left join InvitationRsvp r on r.guestId=g.id where g.invitation.id=:id and g.deleted=false and (:search='' or locate(lower(:search),lower(g.guestName))>0 or locate(lower(:search),lower(coalesce(g.email,'')))>0 or locate(:search,coalesce(g.phoneNumber,''))>0) and (:status='ALL' or (:status='PENDING' and r.id is null) or cast(r.response as string)=:status)")
    Page<Row> search(Long id,String search,String status,Pageable pageable);
    List<InvitationGuest> findByInvitationIdAndDeletedFalseOrderByIdAsc(Long id);
    long countByInvitationIdAndDeletedFalse(Long id);
    interface Totals { long getTotal(); long getPending(); long getAccepted(); long getDeclined(); long getMaybe(); long getSeats(); long getAttendees(); }
    @Query("select count(g) as total,coalesce(sum(case when r.id is null then 1 else 0 end),0) as pending,coalesce(sum(case when r.response=com.invitemagic.rsvp.RsvpResponse.ATTENDING then 1 else 0 end),0) as accepted,coalesce(sum(case when r.response=com.invitemagic.rsvp.RsvpResponse.DECLINED then 1 else 0 end),0) as declined,coalesce(sum(case when r.response=com.invitemagic.rsvp.RsvpResponse.MAYBE then 1 else 0 end),0) as maybe,coalesce(sum(g.invitedSeats),0) as seats,coalesce(sum(case when r.response=com.invitemagic.rsvp.RsvpResponse.ATTENDING then r.attendeeCount else 0 end),0) as attendees from InvitationGuest g left join InvitationRsvp r on r.guestId=g.id where g.invitation.id=:id and g.deleted=false")
    Totals totals(Long id);
}
