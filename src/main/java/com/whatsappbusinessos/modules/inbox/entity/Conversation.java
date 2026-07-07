package com.whatsappbusinessos.modules.inbox.entity;

import com.whatsappbusinessos.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A Conversation represents a WhatsApp thread between the business and a customer.
 *
 * Lifecycle: OPEN → IN_PROGRESS → RESOLVED → CLOSED
 * Can be reopened: CLOSED → OPEN (if customer messages again)
 *
 * SLA tracking:
 *   - slaBreachAt is set when conversation is created based on org SLA settings
 *   - AnalyticsService monitors for breaches and fires SLABreachImminent event
 */
@Entity
@Table(
        name = "conversations",
        indexes = {
                @Index(name = "idx_conversations_org_status", columnList = "organisation_id, status"),
                @Index(name = "idx_conversations_org_agent", columnList = "organisation_id, assigned_agent_id"),
                @Index(name = "idx_conversations_customer", columnList = "customer_id"),
                @Index(name = "idx_conversations_last_msg", columnList = "last_message_at DESC"),
        }
)
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class Conversation extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private com.whatsappbusinessos.modules.customer.entity.Customer customer;

    @Column(name = "assigned_agent_id")
    private UUID assignedAgentId;

    @Column(name = "whatsapp_number_id", nullable = false)
    private String whatsAppNumberId;       // The business's WhatsApp phone number ID

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private ConversationStatus status = ConversationStatus.OPEN;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 20)
    @Builder.Default
    private Channel channel = Channel.WHATSAPP;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "tags", columnDefinition = "text[]")
    @Builder.Default
    private List<String> tags = new ArrayList<>();

    @Column(name = "last_message_at")
    private Instant lastMessageAt;

    @Column(name = "last_message_preview", length = 255)
    private String lastMessagePreview;

    @Column(name = "sla_breach_at")
    private Instant slaBreachAt;

    @Column(name = "first_response_at")
    private Instant firstResponseAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "unread_count", nullable = false)
    @Builder.Default
    private int unreadCount = 0;

    @Column(name = "subject", length = 255)
    private String subject;

    // ── Business logic ────────────────────────────────────────

    public boolean isAssigned() {
        return assignedAgentId != null;
    }

    public boolean isSlaBreached() {
        return slaBreachAt != null && Instant.now().isAfter(slaBreachAt);
    }

    public boolean isOpen() {
        return status == ConversationStatus.OPEN || status == ConversationStatus.IN_PROGRESS;
    }

    public void markResolved(UUID resolvedByAgentId) {
        this.status = ConversationStatus.RESOLVED;
        this.resolvedAt = Instant.now();
    }

    public void reopen() {
        this.status = ConversationStatus.OPEN;
        this.resolvedAt = null;
    }

    public enum ConversationStatus {
        OPEN,
        PENDING,
        IN_PROGRESS,
        RESOLVED,
        CLOSED
    }

    public enum Channel {
        WHATSAPP,
        INSTAGRAM_DM,   // Phase 3
        TELEGRAM        // Phase 3
    }
}
