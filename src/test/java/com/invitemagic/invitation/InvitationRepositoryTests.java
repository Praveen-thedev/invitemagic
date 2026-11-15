package com.invitemagic.invitation;

import com.invitemagic.customer.Customer;
import com.invitemagic.event.WeddingEvent;
import com.invitemagic.template.InvitationTemplate;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@org.springframework.test.context.ContextConfiguration(initializers = com.invitemagic.AuthTestInitializer.class)
@Transactional
class InvitationRepositoryTests {
    @Autowired EntityManager entityManager;
    @Autowired InvitationRepository repository;
    @Autowired InvitationService service;

    @Test
    void paginationCountAndGraphsWorkWithoutLoadingCustomer() {
        Customer customer = new Customer(UUID.randomUUID().toString().replace("-", "").substring(0, 15));
        entityManager.persist(customer);
        com.invitemagic.AuthTestInitializer.authenticate(customer.getId());
        WeddingEvent event = new WeddingEvent(customer, "Ananya", "Arjun",
                LocalDate.of(2099, 2, 15), "Palace", "Delhi");
        entityManager.persist(event);
        InvitationTemplate template = BeanUtils.instantiateClass(InvitationTemplate.class);
        template.setTemplateCode("TEST_" + UUID.randomUUID().toString().substring(0, 8));
        template.setTemplateName("Test Royal Gold");
        template.setCategory("WEDDING");
        entityManager.persist(template);
        Invitation first = new Invitation(event, template);
        Invitation second = new Invitation(event, template);
        entityManager.persist(first);
        entityManager.persist(second);
        entityManager.flush();
        long total = repository.count();
        entityManager.clear();

        var statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        var page = repository.findAll(PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "id")));
        assertEquals(total, page.getTotalElements());
        assertEquals(second.getId(), page.getContent().getFirst().getId());
        var loaded = page.getContent().getFirst();
        var util = entityManager.getEntityManagerFactory().getPersistenceUnitUtil();
        assertTrue(util.isLoaded(loaded, "event"));
        assertTrue(util.isLoaded(loaded, "template"));
        assertFalse(util.isLoaded(loaded.getEvent(), "customer"));
        assertEquals(2, statistics.getPrepareStatementCount(), "one content query and one count query");

        entityManager.clear();
        statistics.clear();
        var details = service.getInvitation(second.getId());
        assertEquals(event.getId(), details.eventId());
        assertEquals(template.getTemplateCode(), details.templateCode());
        assertEquals("Test Royal Gold", details.templateName());
        assertEquals(1, statistics.getPrepareStatementCount(), "detail mapping must not issue N+1 queries");
        assertNull(details.imageUrl());
        assertNull(details.pdfUrl());
    }

    @org.junit.jupiter.api.AfterEach
    void clearAuthentication() { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
}
