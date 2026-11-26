package com.invitemagic.event;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;

public interface WeddingEventRepository extends JpaRepository<WeddingEvent, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "0"))
    @Query("select w from WeddingEvent w where w.id = :id")
    Optional<WeddingEvent> lockForUpdate(long id);

    @Modifying(flushAutomatically = true)
    @Query("update WeddingEvent w set w.ceremonyScheduleVersion = :next where w.id = :id and w.ceremonyScheduleVersion = :expected")
    int advanceCeremonySchedule(long id, long expected, long next);
}
