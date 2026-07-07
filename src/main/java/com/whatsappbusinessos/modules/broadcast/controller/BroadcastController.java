package com.whatsappbusinessos.modules.broadcast.controller;

import com.whatsappbusinessos.common.response.ApiResponse;
import com.whatsappbusinessos.common.response.PagedResponse;
import com.whatsappbusinessos.common.util.SecurityUtils;
import com.whatsappbusinessos.modules.broadcast.dto.BroadcastDtos.*;
import com.whatsappbusinessos.modules.broadcast.service.BroadcastService;
import io.swagger.v3.oas.annotations.Operation;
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
@RequestMapping("/api/v1/broadcasts")
@RequiredArgsConstructor
@Tag(name = "Broadcasts", description = "Bulk messaging campaigns with audience segmentation and analytics")
public class BroadcastController {

    private final BroadcastService broadcastService;

    @PostMapping
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    @Operation(
            summary = "Create broadcast campaign",
            description = """
                    Creates a new broadcast campaign in DRAFT or SCHEDULED status.
                    
                    **Compliance:** All broadcasts MUST use a WhatsApp-approved template.
                    Using non-template messages for broadcasts violates Meta policy
                    and will be rejected at launch time.
                    
                    Opt-out customers are permanently excluded from all broadcasts.
                    """
    )
    public ResponseEntity<ApiResponse<CampaignResponse>> createCampaign(
            @Valid @RequestBody CreateCampaignRequest request) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success(broadcastService.createCampaign(orgId, request),
                        "Campaign created successfully"));
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN', 'SUPERVISOR')")
    @Operation(summary = "List all broadcast campaigns", description = "Returns paginated campaign list with delivery metrics.")
    public ResponseEntity<ApiResponse<PagedResponse<CampaignResponse>>> listCampaigns(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(
                PagedResponse.of(broadcastService.listCampaigns(orgId, PageRequest.of(page, size)))));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN', 'SUPERVISOR')")
    @Operation(summary = "Get campaign details and live delivery metrics")
    public ResponseEntity<ApiResponse<CampaignResponse>> getCampaign(@PathVariable UUID id) {
        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(broadcastService.getCampaign(orgId, id)));
    }

    @PostMapping("/{id}/send")
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    @Operation(
            summary = "Launch campaign delivery",
            description = """
                    Initiates delivery of a DRAFT or SCHEDULED campaign.
                    Returns immediately — delivery happens asynchronously in the background.
                    Monitor progress via GET /broadcasts/{id}.
                    """
    )
    public ResponseEntity<ApiResponse<CampaignResponse>> launchCampaign(@PathVariable UUID id) {
        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(
                broadcastService.launchCampaign(orgId, id),
                "Campaign delivery started"));
    }

    @PostMapping("/{id}/pause")
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    @Operation(summary = "Pause a sending campaign", description = "Pauses delivery mid-send. Can be resumed by launching again.")
    public ResponseEntity<ApiResponse<CampaignResponse>> pauseCampaign(@PathVariable UUID id) {
        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(
                broadcastService.pauseCampaign(orgId, id),
                "Campaign paused"));
    }
}
