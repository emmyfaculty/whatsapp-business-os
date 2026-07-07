package com.whatsappbusinessos.modules.analytics.controller;

import com.whatsappbusinessos.common.response.ApiResponse;
import com.whatsappbusinessos.common.util.SecurityUtils;
import com.whatsappbusinessos.modules.analytics.dto.AnalyticsDtos.*;
import com.whatsappbusinessos.modules.analytics.service.AnalyticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/analytics")
@RequiredArgsConstructor
@Tag(name = "Analytics", description = "Dashboard metrics and performance reporting")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    @GetMapping("/dashboard")
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN', 'SUPERVISOR')")
    @Operation(
            summary = "Executive dashboard metrics",
            description = """
                    Returns real-time operational metrics for the organisation dashboard.
                    Results are cached for 60 seconds for performance.
                    
                    Includes: open conversations, in-progress, resolved today,
                    SLA breaches, total customers, active agents.
                    """
    )
    public ResponseEntity<ApiResponse<DashboardMetrics>> getDashboard() {
        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(analyticsService.getDashboardMetrics(orgId)));
    }

    @GetMapping("/agents/{agentId}")
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN', 'SUPERVISOR')")
    @Operation(
            summary = "Agent performance report",
            description = "Returns conversation handling metrics for a specific agent over a date range."
    )
    public ResponseEntity<ApiResponse<AgentPerformanceReport>> getAgentPerformance(
            @PathVariable UUID agentId,
            @Parameter(description = "Start of period (ISO-8601)", example = "2024-01-01T00:00:00Z")
            @RequestParam(required = false) Instant from,
            @Parameter(description = "End of period (ISO-8601)", example = "2024-01-31T23:59:59Z")
            @RequestParam(required = false) Instant to) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        Instant effectiveTo = to != null ? to : Instant.now();
        Instant effectiveFrom = from != null ? from : effectiveTo.minus(30, ChronoUnit.DAYS);

        return ResponseEntity.ok(ApiResponse.success(
                analyticsService.getAgentPerformance(orgId, agentId, effectiveFrom, effectiveTo)));
    }
}
