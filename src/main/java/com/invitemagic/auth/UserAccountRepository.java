package com.invitemagic.auth;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {
    @EntityGraph(attributePaths = "customer")
    Optional<UserAccount> findByLoginIdentifier(String loginIdentifier);
    boolean existsByLoginIdentifier(String loginIdentifier);
    @Override
    @EntityGraph(attributePaths = "customer")
    Optional<UserAccount> findById(Long id);
}
