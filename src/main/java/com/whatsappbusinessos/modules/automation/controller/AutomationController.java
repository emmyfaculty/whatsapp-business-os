package com.whatsappbusinessos.modules.automation.controller;

import com.whatsappbusinessos.common.response.ApiResponse;
import com.whatsappbusinessos.common.util.SecurityUtils;
import com.whatsappbusinessos.modules.automation.dto.AutomationDtos.*;
import com.whatsappbusinessos.modules.automation.service.AutomationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/automation/rules")
@RequiredArgsConstructor
@Tag(name = "Automation", description = "Rule-based automation for customer engagement and routing")
public class AutomationController {

    private final AutomationService automationService;

    @GetMapping
    @Operation(
            summary = "List all active automation rules",
            description = "Returns all automation rules for the organisation, ordered by priority."
    )
    public ResponseEntity<ApiResponse<List<AutomationRuleResponse>>> listRules() {
        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(automationService.listRules(orgId)));
    }

    @PostMapping
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    @Operation(
            summary = "Create automation rule",
            description = """
                    Creates a trigger → action rule. Only the highest-priority matching rule
                    fires per inbound message (break-on-first-match).
                    
                    **Trigger types:**
                    - `FIRST_MESSAGE` — fires on a customer's very first message
                    - `KEYWORD` — fires when message matches configured keywords
                    - `AWAY_HOURS` — fires when message arrives outside business hours
                    - `FOLLOW_UP_TIMER` — fires X hours after last inbound with no reply
                    
                    **Action types:**
                    - `SEND_MESSAGE` — sends a text reply automatically
                    - `ASSIGN_AGENT` — assigns conversation to a specific agent
                    - `ADD_TAG` — tags the conversation for routing/reporting
                    - `SEND_TEMPLATE` — sends an approved WhatsApp template
                    """
    )
    public ResponseEntity<ApiResponse<AutomationRuleResponse>> createRule(
            @Valid @RequestBody AutomationRuleRequest request) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success(automationService.createRule(orgId, request),
                        "Automation rule created successfully"));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    @Operation(summary = "Update automation rule", description = "Update any field of an existing rule.")
    public ResponseEntity<ApiResponse<AutomationRuleResponse>> updateRule(
            @PathVariable UUID id,
            @Valid @RequestBody AutomationRuleRequest request) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(
                automationService.updateRule(orgId, id, request),
                "Rule updated successfully"));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    @Operation(summary = "Delete automation rule")
    public ResponseEntity<ApiResponse<Void>> deleteRule(@PathVariable UUID id) {
        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        automationService.deleteRule(orgId, id);
        return ResponseEntity.ok(ApiResponse.successMessage("Rule deleted successfully"));
    }
}
