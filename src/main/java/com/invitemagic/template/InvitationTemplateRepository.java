package com.invitemagic.template;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface InvitationTemplateRepository
        extends JpaRepository<InvitationTemplate, Long> {

    Optional<InvitationTemplate> findByTemplateCodeAndActiveTrue(
            String templateCode);

    List<InvitationTemplate> findByActiveTrueOrderByTemplateNameAsc();

    @Query("select t.templateCode from InvitationTemplate t")
    List<String> findTemplateCodes();
}
