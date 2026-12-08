package com.invitemagic.storage;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.domain.Pageable;
import java.util.*;

public interface AssetVersionRepository extends JpaRepository<AssetVersion,String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select v from AssetVersion v where v.id=:id")
    Optional<AssetVersion> lock(String id);
    @Query("select coalesce(sum(v.reservedBytes),0) from AssetVersion v where v.customerId=:customer and v.state<>'DELETED'")
    long usedBytes(Long customer);
    List<AssetVersion> findByIdGreaterThanOrderByIdAsc(String cursor,Pageable page);
    boolean existsBySourceDirectory(String directory);
    @Query(value = """
            SELECT COUNT(*) FROM wedding_microsite_publications p
            JOIN wedding_microsites s ON s.active_publication=p.id WHERE p.card_version=:id
            """, nativeQuery = true)
    long countActiveWebsiteReferences(String id);
}
