package com.invitemagic.invitation;

import com.invitemagic.invitation.dto.*;
import com.invitemagic.invitation.generation.InvitationGenerationService;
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

    private final InvitationRepository invitationRepository;
    private final InvitationGenerationService generation;
    private final Path storagePath;
    private final CurrentCustomer currentCustomer;

    public InvitationService(
            InvitationRepository invitationRepository,
            CurrentCustomer currentCustomer,
            InvitationGenerationService generation,
            @Value("${app.storage.location}") String storageLocation) {

        this.invitationRepository = invitationRepository;
        this.generation = generation;
        this.currentCustomer = currentCustomer;
        this.storagePath = Path.of(storageLocation)
                .toAbsolutePath()
                .normalize();
    }

    public InvitationResponse createInvitation(
            CreateInvitationRequest request) throws Exception {
        return generation.create(request,null);
    }

    public InvitationResponse createInvitation(CreateInvitationRequest request,String key) {
        return generation.create(request,key);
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
        boolean ready="GENERATED".equals(invitation.getStatus());
        return new InvitationDetailResponse(
                invitation.getId(),
                invitation.getEvent().getId(),
                invitation.getTemplate().getTemplateCode(),
                invitation.getTemplate().getTemplateName(),
                invitation.getStatus(),
                !ready || invitation.getPngPath() == null || invitation.getPngPath().isBlank()
                        ? null : baseUrl + "/image",
                !ready || invitation.getPdfPath() == null || invitation.getPdfPath().isBlank()
                        ? null : baseUrl + "/pdf",
                invitation.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public Path getFile(Long invitationId, String type) {

        Invitation invitation = invitationRepository
                .findByIdAndEventCustomerId(invitationId, currentCustomer.customerId())
                .orElseThrow(() -> currentCustomer.notFound(invitationId));

        if (!"GENERATED".equals(invitation.getStatus())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"File is not available");
        }
        String filePath = switch (type) {
            case "image" -> invitation.getPngPath();
            case "pdf" -> invitation.getPdfPath();
            default -> throw new IllegalArgumentException(
                    "Unsupported file type");
        };

        return new StoredInvitationFiles(storagePath.toString()).resolve(filePath);
    }
}
