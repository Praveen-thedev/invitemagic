package com.invitemagic.event.ceremony;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface WeddingCeremonyRepository extends JpaRepository<WeddingCeremony, Long> {
    List<WeddingCeremony> findByWeddingIdOrderByDisplayOrderAscIdAsc(Long id);
}
