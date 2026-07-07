package com.whatsappbusinessos.modules.inbox.controller;

import com.whatsappbusinessos.common.response.ApiResponse;
import com.whatsappbusinessos.common.response.PagedResponse;
import com.whatsappbusinessos.common.util.SecurityUtils;
import com.whatsappbusinessos.modules.inbox.dto.InboxDtos.*;
import com.whatsappbusinessos.modules.inbox.service.InboxService;
import com.whatsappbusinessos.modules.inbox.service.MessageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/conversations")
@RequiredArgsConstructor
@Tag(name = "Inbox", description = "Shared team inbox — conversation management, assignment, messaging")
public class InboxController {

    private final InboxService inboxService;
    private final MessageService messageService;

    @GetMapping
    @Operation(
            summary = "List conversations",
            description = """
                    Returns paginated conversations for the current organisation.
                    Supports filtering by status, agent, tag, channel, date range, and SLA breach.
                    Results are ordered by most recent message first.
                    """
    )
    public ResponseEntity<ApiResponse<PagedResponse<ConversationSummary>>> listConversations(
            @Parameter(description = "Filter by status: OPEN, PENDING, IN_PROGRESS, RESOLVED, CLOSED")
            @RequestParam(required = false) String status,
            @Parameter(description = "Filter by assigned agent UUID")
            @RequestParam(required = false) UUID agentId,
            @Parameter(description = "Filter by tag")
            @RequestParam(required = false) String tag,
            @Parameter(description = "Show only SLA-breached conversations")
            @RequestParam(required = false) Boolean slaBreached,
            @Parameter(description = "Full-text search across messages")
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();

        ConversationFilter filter = new ConversationFilter();
        filter.setStatus(status);
        filter.setAssignedAgentId(agentId);
        filter.setTag(tag);
        filter.setSlaBreached(slaBreached);
        filter.setSearch(search);

        return ResponseEntity.ok(ApiResponse.success(
                inboxService.listConversations(orgId, filter,
                        PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "lastMessageAt")))));
    }

    @GetMapping("/{id}")
    @Operation(
            summary = "Get conversation with full message history",
            description = "Returns conversation details including all messages and customer profile."
    )
    public ResponseEntity<ApiResponse<ConversationDetail>> getConversation(
            @PathVariable UUID id) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(inboxService.getConversation(orgId, id)));
    }

    @PatchMapping("/{id}/assign")
    @Operation(
            summary = "Assign conversation to agent",
            description = "Assigns or reassigns a conversation to an agent. Pass null agentId to unassign. SUPERVISOR+ only."
    )
    public ResponseEntity<ApiResponse<ConversationSummary>> assignConversation(
            @PathVariable UUID id,
            @Valid @RequestBody AssignRequest request) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(
                inboxService.assignConversation(orgId, id, request),
                "Conversation assigned successfully"));
    }

    @PatchMapping("/{id}/status")
    @Operation(
            summary = "Update conversation status",
            description = "Change status to OPEN, IN_PROGRESS, RESOLVED, or CLOSED."
    )
    public ResponseEntity<ApiResponse<ConversationSummary>> updateStatus(
            @PathVariable UUID id,
            @Valid @RequestBody StatusUpdateRequest request) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(
                inboxService.updateStatus(orgId, id, request, SecurityUtils.getCurrentUserId()),
                "Status updated"));
    }

    @PostMapping("/{id}/notes")
    @Operation(
            summary = "Add internal note",
            description = "Adds an internal note visible only to agents — NEVER sent to the customer."
    )
    public ResponseEntity<ApiResponse<NoteResponse>> addNote(
            @PathVariable UUID id,
            @Valid @RequestBody AddNoteRequest request) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(
                inboxService.addNote(orgId, id, request, SecurityUtils.getCurrentUserId()),
                "Note added"));
    }

    @PatchMapping("/{id}/tags")
    @Operation(
            summary = "Update conversation tags",
            description = "Replaces all tags on a conversation. Send empty array to clear tags."
    )
    public ResponseEntity<ApiResponse<ConversationSummary>> updateTags(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateTagsRequest request) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(
                inboxService.updateTags(orgId, id, request)));
    }

    @PostMapping("/{id}/messages")
    @Operation(
            summary = "Send message in conversation",
            description = "Sends a WhatsApp message to the customer in this conversation."
    )
    public ResponseEntity<ApiResponse<MessageResponse>> sendMessage(
            @PathVariable UUID id,
            @Valid @RequestBody SendMessageRequest request) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(
                messageService.sendTextMessage(orgId, id, request, SecurityUtils.getCurrentUserId()),
                "Message sent"));
    }
}
