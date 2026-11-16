package com.invitemagic.invitation;

import com.invitemagic.event.WeddingEvent;
import com.invitemagic.invitation.dto.InvitationDetailResponse;
import com.invitemagic.invitation.dto.InvitationResponse;
import com.invitemagic.template.InvitationTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.domain.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class InvitationManagementTests {
    private InvitationRepository repository;
    private InvitationService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        repository = mock(InvitationRepository.class);
        com.invitemagic.auth.CurrentCustomer current = mock(com.invitemagic.auth.CurrentCustomer.class);
        when(current.customerId()).thenReturn(42L);
        when(current.notFound(anyLong())).thenReturn(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
        service = new InvitationService(repository, current, null, null);
        mvc = MockMvcBuilders.standaloneSetup(new InvitationController(service,null)).build();
    }

    private Invitation invitation(boolean files) {
        WeddingEvent event = mock(WeddingEvent.class);
        when(event.getId()).thenReturn(12L);
        InvitationTemplate template = mock(InvitationTemplate.class);
        when(template.getTemplateCode()).thenReturn("ROYAL_GOLD");
        when(template.getTemplateName()).thenReturn("Royal Gold");
        Invitation invitation = new Invitation(event, template);
        invitation.setId(7L);
        ReflectionTestUtils.setField(invitation, "createdAt", LocalDateTime.of(2026, 11, 14, 10, 0));
        if (files) invitation.setFiles("private/output.png", "private/output.pdf");
        return invitation;
    }

    @Test
    void listingUsesPaginationAndDescendingDefault() throws Exception {
        when(repository.findByEventCustomerId(eq(42L), any(Pageable.class))).thenAnswer(call ->
                new PageImpl<>(List.of(invitation(true)), call.getArgument(1), 21));
        mvc.perform(get("/api/v1/invitations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(7))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(21));
        verify(repository).findByEventCustomerId(eq(42L), eq(PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "id"))));
        mvc.perform(get("/api/v1/invitations?page=1&size=2&sort=id,asc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.number").value(1));
        verify(repository).findByEventCustomerId(eq(42L), eq(PageRequest.of(1, 2, Sort.by("id"))));
    }

    @Test
    void detailIncludesTemplateAndRelativeUrlsWithoutPaths() throws Exception {
        Invitation invitation = invitation(true);
        when(repository.findByIdAndEventCustomerId(7L, 42L)).thenReturn(Optional.of(invitation));
        mvc.perform(get("/api/v1/invitations/7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value(12))
                .andExpect(jsonPath("$.templateCode").value("ROYAL_GOLD"))
                .andExpect(jsonPath("$.templateName").value("Royal Gold"))
                .andExpect(jsonPath("$.imageUrl").value("/api/v1/invitations/7/image"))
                .andExpect(jsonPath("$.pdfUrl").value("/api/v1/invitations/7/pdf"))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.pngPath").doesNotExist())
                .andExpect(jsonPath("$.customer").doesNotExist());
    }

    @Test
    void missingInvitationReturns404() throws Exception {
        when(repository.findByIdAndEventCustomerId(99L, 42L)).thenReturn(Optional.empty());
        mvc.perform(get("/api/v1/invitations/99")).andExpect(status().isNotFound());
    }

    @Test
    void missingOrBlankFilesHaveNullUrls() {
        Invitation invitation = invitation(false);
        when(repository.findByIdAndEventCustomerId(7L, 42L)).thenReturn(Optional.of(invitation));
        InvitationDetailResponse response = service.getInvitation(7L);
        assertNull(response.imageUrl());
        assertNull(response.pdfUrl());
        invitation.setFiles(" ", "");
        assertNull(service.getInvitation(7L).imageUrl());
        assertNull(service.getInvitation(7L).pdfUrl());
    }

    @Test
    void invalidPaginationAndSortReturn400WithoutQuerying() throws Exception {
        for (String query : List.of("page=-1", "size=0", "size=101", "page=abc",
                "page=2147483648", "page=2147483647&size=100", "sort=customer.phoneNumber,asc", "sort=id,invalid",
                "sort=id,desc,extra", "sort=", "size=abc")) {
            mvc.perform(get("/api/v1/invitations?" + query)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(repository);
    }

    @Test
    void repeatedSortsAndTieBreakerAreSupported() throws Exception {
        when(repository.findByEventCustomerId(eq(42L), any(Pageable.class))).thenAnswer(call -> Page.empty(call.getArgument(1)));
        mvc.perform(get("/api/v1/invitations?sort=status,asc&sort=createdAt,desc"))
                .andExpect(status().isOk());
        verify(repository).findByEventCustomerId(eq(42L), eq(PageRequest.of(0, 10, Sort.by(
                Sort.Order.asc("status"), Sort.Order.desc("createdAt"), Sort.Order.desc("id")))));
    }

    @Test
    void unsortedServiceRequestDefaultsToNewestFirst() {
        when(repository.findByEventCustomerId(eq(42L), any(Pageable.class))).thenReturn(Page.empty());
        service.getInvitations(PageRequest.of(0, 10));
        verify(repository).findByEventCustomerId(eq(42L), eq(PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "id"))));
    }

    @Test
    void existingCreationAndDownloadsKeepTheirRoutesAndResponses(@TempDir Path directory) throws Exception {
        InvitationService mockedService = mock(InvitationService.class);
        var downloads=mock(com.invitemagic.storage.AuthorizedAssetDownloads.class);
        MockMvc existing = MockMvcBuilders.standaloneSetup(new InvitationController(mockedService,downloads)).build();
        when(mockedService.createInvitation(any())).thenReturn(new InvitationResponse(
                7L, "GENERATED", "/api/v1/invitations/7/image", "/api/v1/invitations/7/pdf"));
        existing.perform(post("/api/v1/invitations").contentType("application/json").content("""
                {"phoneNumber":"9876543210","customerName":"Customer","brideName":"Ananya",
                 "groomName":"Arjun","weddingDate":"2099-02-15","venue":"Palace",
                 "city":"Delhi","templateCode":"ROYAL_GOLD"}
                """))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.invitationId").value(7))
                .andExpect(jsonPath("$.pngUrl").value("/api/v1/invitations/7/image"));
        for (String type : List.of("image", "pdf")) {
            Path file = Files.write(directory.resolve(type + ".bin"), new byte[]{1, 2, 3});
            when(mockedService.getFile(7L, type)).thenReturn(file);
            when(downloads.privateFile(7L,type.equals("pdf"))).thenReturn(new com.invitemagic.storage.AssetDownload(new org.springframework.core.io.ByteArrayResource(new byte[]{1,2,3}),3));
            existing.perform(get("/api/v1/invitations/7/" + type))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(type.equals("image") ? "image/png" : "application/pdf"))
                    .andExpect(content().bytes(new byte[]{1, 2, 3}));
        }
    }
}

