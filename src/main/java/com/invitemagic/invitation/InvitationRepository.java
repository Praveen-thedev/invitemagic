package com.invitemagic.invitation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface InvitationRepository
        extends JpaRepository<Invitation, Long> {
    boolean existsByPngPathOrPdfPath(String pngPath,String pdfPath);
    boolean existsByPngKeyOrPdfKey(String pngKey,String pdfKey);
    @EntityGraph(attributePaths={"event"})
    java.util.List<Invitation> findByIdGreaterThanOrderByIdAsc(Long id,Pageable page);
    @Query("select count(i) from Invitation i where i.pngKey=:reference or i.pdfKey=:reference")
    long countKeyReferences(String reference);
    @Query("select count(i) from Invitation i where i.pngPath=:reference or i.pdfPath=:reference")
    long countLegacyReferences(String reference);
    @Override
    @EntityGraph(attributePaths = {"event", "template"})
    Page<Invitation> findAll(Pageable pageable);

    @EntityGraph(attributePaths = {"event", "template"})
    Optional<Invitation> findWithDetailsById(Long id);

    @EntityGraph(attributePaths = {"event", "template"})
    Page<Invitation> findByEventCustomerId(Long customerId, Pageable pageable);

    @EntityGraph(attributePaths = {"event", "template"})
    Optional<Invitation> findByIdAndEventCustomerId(Long id, Long customerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "0"))
    @Query("select i from Invitation i where i.id = :id and i.event.customer.id = :customerId")
    Optional<Invitation> findOwnedForUpdate(@Param("id") Long id, @Param("customerId") Long customerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "0"))
    @Query("select i from Invitation i where i.id = :id")
    Optional<Invitation> findForUpdate(@Param("id") Long id);
}
