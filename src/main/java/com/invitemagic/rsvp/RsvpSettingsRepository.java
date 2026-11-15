package com.invitemagic.rsvp;
import org.springframework.data.jpa.repository.JpaRepository;
public interface RsvpSettingsRepository extends JpaRepository<RsvpSettings,Long> {
    @Override @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_READ)
    java.util.Optional<RsvpSettings> findById(Long id);
}
