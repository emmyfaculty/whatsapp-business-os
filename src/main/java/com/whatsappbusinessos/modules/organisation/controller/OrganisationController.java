package com.whatsappbusinessos.modules.organisation.controller;

import com.whatsappbusinessos.common.response.ApiResponse;
import com.whatsappbusinessos.common.response.PagedResponse;
import com.whatsappbusinessos.common.util.SecurityUtils;
import com.whatsappbusinessos.modules.organisation.dto.OrganisationDtos.*;
import com.whatsappbusinessos.modules.organisation.service.OrganisationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/organisations")
@RequiredArgsConstructor
@Tag(name = "Organisations", description = "Organisation profile, settings, and team management")
public class OrganisationController {

    private final OrganisationService organisationService;

    @GetMapping("/{id}")
    @Operation(summary = "Get organisation details",
               description = "Returns the organisation profile including subscription plan and settings.")
    public ResponseEntity<ApiResponse<OrganisationResponse>> getOrganisation(
            @PathVariable UUID id) {

        SecurityUtils.assertSameOrganisation(id);
        return ResponseEntity.ok(ApiResponse.success(organisationService.getOrganisation(id)));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    @Operation(summary = "Update organisation profile",
               description = "Update name, industry, timezone, logo, or settings. OWNER/ADMIN only.")
    public ResponseEntity<ApiResponse<OrganisationResponse>> updateOrganisation(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateOrganisationRequest request) {

        SecurityUtils.assertSameOrganisation(id);
        OrganisationResponse response = organisationService.updateOrganisation(
                id, request, SecurityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(response, "Organisation updated successfully"));
    }

    @PostMapping("/{id}/invitations")
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    @Operation(summary = "Invite agent to organisation",
               description = "Creates a user account and sends an invitation email. OWNER/ADMIN only.")
    public ResponseEntity<ApiResponse<AgentResponse>> inviteAgent(
            @PathVariable UUID id,
            @Valid @RequestBody InviteAgentRequest request) {

        SecurityUtils.assertSameOrganisation(id);
        AgentResponse agent = organisationService.inviteAgent(
                id, request, SecurityUtils.getCurrentUserId());
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success(agent, "Invitation sent successfully"));
    }

    @GetMapping("/{id}/agents")
    @Operation(summary = "List all agents in organisation",
               description = "Returns paginated list of all team members.")
    public ResponseEntity<ApiResponse<PagedResponse<AgentResponse>>> listAgents(
            @PathVariable UUID id,
            @Parameter(description = "Page number (0-based)") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {

        SecurityUtils.assertSameOrganisation(id);
        return ResponseEntity.ok(ApiResponse.success(
                organisationService.listAgents(id, PageRequest.of(page, size))));
    }

    @PatchMapping("/{id}/agents/{agentId}")
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    @Operation(summary = "Update agent role or status",
               description = "Change an agent's role, activate/deactivate, or set working hours. OWNER/ADMIN only.")
    public ResponseEntity<ApiResponse<AgentResponse>> updateAgent(
            @PathVariable UUID id,
            @PathVariable UUID agentId,
            @Valid @RequestBody UpdateAgentRequest request) {

        SecurityUtils.assertSameOrganisation(id);
        AgentResponse agent = organisationService.updateAgent(
                id, agentId, request, SecurityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(agent, "Agent updated successfully"));
    }
}
