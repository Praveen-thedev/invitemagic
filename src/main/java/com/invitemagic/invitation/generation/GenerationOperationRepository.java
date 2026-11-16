package com.invitemagic.invitation.generation;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;

public interface GenerationOperationRepository extends JpaRepository<GenerationOperation,Long> {
    Optional<GenerationOperation> findByCustomerIdAndKeyHash(Long customerId,String keyHash);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@jakarta.persistence.QueryHint(name="jakarta.persistence.lock.timeout",value="0"))
    @Query("select g from GenerationOperation g where g.id=:id")
    Optional<GenerationOperation> lockById(Long id);
    Optional<GenerationOperation> findByInvitationId(Long invitationId);
    List<GenerationOperation> findByStateAndLeaseUntilBeforeOrderByIdAsc(String state,Instant before,Pageable page);
}
