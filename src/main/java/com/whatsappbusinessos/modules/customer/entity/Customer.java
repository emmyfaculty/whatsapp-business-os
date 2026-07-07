package com.whatsappbusinessos.modules.customer.entity;

import com.whatsappbusinessos.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Customer — automatically created on first WhatsApp contact.
 *
 * Phone number is the primary identifier (deduplicated per org).
 * Custom fields support industry-specific data (order IDs, policy numbers, etc.)
 * without requiring schema changes.
 *
 * Opt-out flag: when true, the customer is excluded from all broadcasts.
 */
@Entity
@Table(
        name = "customers",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_customer_org_phone",
                columnNames = {"organisation_id", "phone_number"}
        ),
        indexes = {
                @Index(name = "idx_customers_org_phone",  columnList = "organisation_id, phone_number"),
                @Index(name = "idx_customers_last_intx",  columnList = "organisation_id, last_interaction_at DESC"),
        }
)
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class Customer extends BaseEntity {

    @Column(name = "phone_number", nullable = false, length = 20)
    private String phoneNumber;             // E.164 format: +2348012345678

    @Column(name = "full_name", length = 200)
    private String fullName;

    @Column(name = "email", length = 255)
    private String email;

    @Column(name = "location", length = 200)
    private String location;

    @Column(name = "wa_profile_name", length = 200)
    private String waProfileName;           // Name from WhatsApp profile

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "labels", columnDefinition = "text[]")
    @Builder.Default
    private List<String> labels = new ArrayList<>();

    /**
     * Industry-specific custom fields.
     * Example: { "order_id": "ORD-001", "policy_number": "POL-123" }
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "custom_fields", columnDefinition = "jsonb")
    @Builder.Default
    private Map<String, Object> customFields = new HashMap<>();

    @Column(name = "last_interaction_at")
    private Instant lastInteractionAt;

    @Column(name = "opt_out", nullable = false)
    @Builder.Default
    private boolean optOut = false;

    @Column(name = "engagement_score", nullable = false)
    @Builder.Default
    private int engagementScore = 0;

    // ── Business logic ────────────────────────────────────────

    /**
     * Display name for the customer — prefers full name, falls back to
     * WhatsApp profile name, then phone number.
     */
    public String getDisplayName() {
        if (fullName != null && !fullName.isBlank()) return fullName;
        if (waProfileName != null && !waProfileName.isBlank()) return waProfileName;
        return phoneNumber;
    }

    public void addLabel(String label) {
        if (!labels.contains(label)) labels.add(label);
    }

    public void removeLabel(String label) {
        labels.remove(label);
    }

    public void recordInteraction() {
        this.lastInteractionAt = Instant.now();
        this.engagementScore = Math.min(this.engagementScore + 1, 1000);
    }
}
