package com.invitemagic.messaging;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface InvitationMessageRepository extends JpaRepository<InvitationMessage, Long> {
    Optional<InvitationMessage> findByInvitationIdAndLanguage(Long invitationId, String language);
}
