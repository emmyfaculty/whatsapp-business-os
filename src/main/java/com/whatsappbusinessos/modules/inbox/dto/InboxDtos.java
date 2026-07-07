package com.whatsappbusinessos.modules.inbox.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class InboxDtos {

    private InboxDtos() {}

    // ── Filter / Query ────────────────────────────────────────

    @Getter
    @Setter
    @Schema(description = "Conversation list filter")
    public static class ConversationFilter {
        private String status;
        private UUID assignedAgentId;
        private String tag;
        private String channel;
        private Boolean slaBreached;
        private Instant fromDate;
        private Instant toDate;
        private String search;            // Full-text search across messages
    }

    // ── Requests ──────────────────────────────────────────────

    @Getter
    @Setter
    public static class AssignRequest {
        @Schema(description = "Agent UUID to assign to. Null to unassign.")
        private UUID agentId;
    }

    @Getter
    @Setter
    public static class StatusUpdateRequest {
        @NotBlank
        @Schema(description = "New status", allowableValues = {"OPEN", "PENDING", "IN_PROGRESS", "RESOLVED", "CLOSED"})
        private String status;
    }

    @Getter
    @Setter
    public static class AddNoteRequest {
        @NotBlank(message = "Note content is required")
        @Schema(description = "Internal note content (not sent to customer)", example = "Customer called to confirm pickup at 3pm")
        private String content;

        @Schema(description = "Agent UUIDs to @mention in this note")
        private List<UUID> mentionedAgentIds;
    }

    @Getter
    @Setter
    public static class UpdateTagsRequest {
        @NotNull
        @Schema(description = "Complete list of tags for this conversation")
        private List<String> tags;
    }

    @Getter
    @Setter
    public static class SendMessageRequest {
        @NotBlank(message = "Message content is required")
        @Schema(description = "Message text to send")
        private String content;

        @Schema(description = "WhatsApp message ID to reply to (for threading)")
        private String replyToWaMessageId;
    }

    // ── Responses ─────────────────────────────────────────────

    @Getter
    @Builder
    @Schema(description = "Conversation summary for list views")
    public static class ConversationSummary {
        private final UUID id;
        private final UUID customerId;
        private final String customerName;
        private final String customerPhone;
        private final UUID assignedAgentId;
        private final String status;
        private final String channel;
        private final List<String> tags;
        private final Instant lastMessageAt;
        private final String lastMessagePreview;
        private final int unreadCount;
        private final boolean slaBreached;
        private final Instant slaBreachAt;
        private final Instant createdAt;
    }

    @Getter
    @Builder
    @Schema(description = "Full conversation with message history")
    public static class ConversationDetail {
        private final ConversationSummary summary;
        private final List<MessageResponse> messages;
    }

    @Getter
    @Builder
    @Schema(description = "Individual message")
    public static class MessageResponse {
        private final UUID id;
        private final String direction;
        private final String content;
        private final String mediaUrl;
        private final String mediaType;
        private final String messageType;
        private final String deliveryStatus;
        private final UUID sentByAgentId;
        private final boolean automated;
        private final String waMessageId;
        private final Instant createdAt;
    }

    @Getter
    @Builder
    @Schema(description = "Internal note response")
    public static class NoteResponse {
        private final UUID id;
        private final String content;
        private final UUID agentId;
        private final List<UUID> mentionedAgentIds;
        private final Instant createdAt;
    }
}
