package com.whatsappbusinessos.modules.broadcast.entity;

import com.whatsappbusinessos.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;

/**
 * Broadcast campaign — bulk message delivery to a segmented customer audience.
 *
 * Only WhatsApp-approved templates can be used for broadcasts (Meta policy).
 * The audience is defined as a JSONB filter — applied at send time to pull
 * the matching customer set.
 *
 * Delivery counters (sent/delivered/read/failed) are updated in real time
 * as delivery status webhooks arrive from Meta.
 */
@Entity
@Table(
        name = "broadcast_campaigns",
        indexes = {
                @Index(name = "idx_campaigns_org_status", columnList = "organisation_id, status"),
                @Index(name = "idx_campaigns_scheduled", columnList = "scheduled_at"),
        }
)
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class BroadcastCampaign extends BaseEntity {

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "template_name", length = 200)
    private String templateName;        // WhatsApp-approved template name

    @Column(name = "template_id", length = 200)
    private String templateId;

    /**
     * Audience filter — stored as JSON, resolved to SQL at send time.
     *
     * Example:
     * {
     *   "labels": ["vip", "logistics"],
     *   "last_interaction_before_days": 30,
     *   "custom_fields": { "city": "Lagos" },
     *   "opt_out": false
     * }
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "audience_filter", columnDefinition = "jsonb")
    private Map<String, Object> audienceFilter;

    @Column(name = "message_body", columnDefinition = "TEXT")
    private String messageBody;

    @Column(name = "scheduled_at")
    private Instant scheduledAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private CampaignStatus status = CampaignStatus.DRAFT;

    @Column(name = "total_recipients", nullable = false)
    @Builder.Default
    private int totalRecipients = 0;

    @Column(name = "sent_count", nullable = false)
    @Builder.Default
    private int sentCount = 0;

    @Column(name = "delivered_count", nullable = false)
    @Builder.Default
    private int deliveredCount = 0;

    @Column(name = "read_count", nullable = false)
    @Builder.Default
    private int readCount = 0;

    @Column(name = "failed_count", nullable = false)
    @Builder.Default
    private int failedCount = 0;

    // ── Computed metrics ─────────────────────────────────────

    public double getDeliveryRate() {
        if (sentCount == 0) return 0.0;
        return (double) deliveredCount / sentCount * 100;
    }

    public double getReadRate() {
        if (deliveredCount == 0) return 0.0;
        return (double) readCount / deliveredCount * 100;
    }

    public boolean canBeLaunched() {
        return status == CampaignStatus.DRAFT || status == CampaignStatus.SCHEDULED;
    }

    public enum CampaignStatus {
        DRAFT,
        SCHEDULED,
        SENDING,
        PAUSED,
        COMPLETED,
        CANCELLED,
        FAILED
    }
}
