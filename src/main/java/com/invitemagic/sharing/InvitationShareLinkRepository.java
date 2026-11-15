package com.invitemagic.sharing;

import org.springframework.data.jpa.repository.*;
import java.util.*;
import java.time.Instant;

public interface InvitationShareLinkRepository extends JpaRepository<InvitationShareLink,Long> {
    boolean existsByTokenHash(String hash);
    @EntityGraph(attributePaths={"invitation", "invitation.event"})
    Optional<InvitationShareLink> findByTokenHash(String hash);
    List<InvitationShareLink> findByInvitationIdOrderByIdDesc(Long invitationId);
    Optional<InvitationShareLink> findByIdAndInvitationId(Long id, Long invitationId);
    @Query("select count(s) from InvitationShareLink s where s.invitation.id=:id and s.guestId is null and s.revokedAt is null and (s.expiresAt is null or s.expiresAt>:now)")
    long countActive(Long id, Instant now);
    @Query("select count(s) from InvitationShareLink s where s.guestId=:guestId and s.revokedAt is null and (s.expiresAt is null or s.expiresAt>:now)")
    long countGuestActive(Long guestId,Instant now);
}
