package com.invitemagic.invitation;

import com.invitemagic.customer.*;
import com.invitemagic.event.*;
import com.invitemagic.invitation.dto.*;
import com.invitemagic.rendering.InvitationRenderer;
import com.invitemagic.template.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Path;
import java.nio.file.Files;
import java.io.IOException;
import com.invitemagic.auth.CurrentCustomer;

@Service
public class InvitationService {

    private final CustomerRepository customerRepository;
    private final WeddingEventRepository eventRepository;
    private final InvitationTemplateRepository templateRepository;
    private final InvitationRepository invitationRepository;
    private final InvitationRenderer renderer;
    private final Path storagePath;
    private final CurrentCustomer currentCustomer;

    public InvitationService(
            CustomerRepository customerRepository,
            WeddingEventRepository eventRepository,
            InvitationTemplateRepository templateRepository,
            InvitationRepository invitationRepository,
            InvitationRenderer renderer,
            CurrentCustomer currentCustomer,
            @Value("${app.storage.location}") String storageLocation) {

        this.customerRepository = customerRepository;
        this.eventRepository = eventRepository;
        this.templateRepository = templateRepository;
        this.invitationRepository = invitationRepository;
        this.renderer = renderer;
        this.currentCustomer = currentCustomer;
        this.storagePath = Path.of(storageLocation)
                .toAbsolutePath()
                .normalize();
    }

    @Transactional(rollbackFor = Exception.class)
    public InvitationResponse createInvitation(
            CreateInvitationRequest request) throws Exception {

        Customer customer = customerRepository.getReferenceById(currentCustomer.customerId());

        InvitationTemplate template = templateRepository
                .findByTemplateCodeAndActiveTrue(request.templateCode())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Invalid or inactive template"));

        WeddingEvent event = new WeddingEvent(
                customer,
                request.brideName(),
                request.groomName(),
                request.weddingDate(),
                request.venue(),
                request.city()
        );

        event = eventRepository.save(event);

       // Invitation invitation = invitationRepository.save(new Invitation(event, template));
        Invitation invitation = new Invitation(event, template);
        invitation.setStatus("PROCESSING");

        invitation = invitationRepository.saveAndFlush(invitation);

        InvitationRenderer.GeneratedFiles files = renderer.render(
                event,
                invitation.getId(),
                template.getTemplateCode(),
                storagePath
        );

        invitation.setFiles(
                files.png().toString(),
                files.pdf().toString()
        );
        invitation.setStatus("GENERATED");

        invitationRepository.save(invitation);

        Long id = invitation.getId();

        return new InvitationResponse(
                id,
                "GENERATED",
                "/api/v1/invitations/" + id + "/image",
                "/api/v1/invitations/" + id + "/pdf"
        );
    }

    @Transactional(readOnly = true)
    public Page<InvitationDetailResponse> getInvitations(Pageable pageable) {
        if (pageable.isUnpaged()) {
            pageable = PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "id"));
        } else if (pageable.getSort().isUnsorted()) {
            pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                    Sort.by(Sort.Direction.DESC, "id"));
        }
        return invitationRepository.findByEventCustomerId(currentCustomer.customerId(), pageable).map(this::toDetailResponse);
    }

    @Transactional(readOnly = true)
    public InvitationDetailResponse getInvitation(Long id) {
        return invitationRepository.findByIdAndEventCustomerId(id, currentCustomer.customerId())
                .map(this::toDetailResponse)
                .orElseThrow(() -> currentCustomer.notFound(id));
    }

    InvitationDetailResponse toDetailResponse(Invitation invitation) {
        String baseUrl = "/api/v1/invitations/" + invitation.getId();
        return new InvitationDetailResponse(
                invitation.getId(),
                invitation.getEvent().getId(),
                invitation.getTemplate().getTemplateCode(),
                invitation.getTemplate().getTemplateName(),
                invitation.getStatus(),
                invitation.getPngPath() == null || invitation.getPngPath().isBlank()
                        ? null : baseUrl + "/image",
                invitation.getPdfPath() == null || invitation.getPdfPath().isBlank()
                        ? null : baseUrl + "/pdf",
                invitation.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public Path getFile(Long invitationId, String type) {

        Invitation invitation = invitationRepository
                .findByIdAndEventCustomerId(invitationId, currentCustomer.customerId())
                .orElseThrow(() -> currentCustomer.notFound(invitationId));

        String filePath = switch (type) {
            case "image" -> invitation.getPngPath();
            case "pdf" -> invitation.getPdfPath();
            default -> throw new IllegalArgumentException(
                    "Unsupported file type");
        };

        return new StoredInvitationFiles(storagePath.toString()).resolve(filePath);
    }
}
