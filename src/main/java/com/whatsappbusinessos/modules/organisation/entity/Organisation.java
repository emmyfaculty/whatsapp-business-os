package com.whatsappbusinessos.modules.organisation.entity;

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
 * Organisation — the multi-tenancy root entity.
 *
 * Every piece of data in the platform belongs to an Organisation.
 * The organisation_id on BaseEntity is set to this entity's own id
 * (organisations are their own tenant root).
 *
 * Subscription plan is denormalised here for fast plan-check lookups
 * without joining to the subscriptions table on every request.
 */
@Entity
@Table(name = "organisations")
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class Organisation extends BaseEntity {

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "slug", nullable = false, unique = true, length = 220)
    private String slug;

    @Column(name = "industry", length = 100)
    private String industry;

    @Column(name = "timezone", nullable = false, length = 50)
    @Builder.Default
    private String timezone = "Africa/Lagos";

    @Column(name = "logo_url")
    private String logoUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "subscription_plan", nullable = false, length = 20)
    @Builder.Default
    private SubscriptionPlan subscriptionPlan = SubscriptionPlan.TRIAL;

    @Enumerated(EnumType.STRING)
    @Column(name = "subscription_status", nullable = false, length = 20)
    @Builder.Default
    private SubscriptionStatus subscriptionStatus = SubscriptionStatus.ACTIVE;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "whatsapp_numbers", columnDefinition = "text[]")
    @Builder.Default
    private List<String> whatsAppNumbers = new ArrayList<>();

    /**
     * Flexible settings bag for org-level configuration.
     * Avoids schema migrations for minor config additions.
     *
     * Keys include: sla_first_response_minutes, sla_resolution_minutes,
     *               business_hours_start, business_hours_end, etc.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "settings", columnDefinition = "jsonb")
    @Builder.Default
    private Map<String, Object> settings = new HashMap<>();

    @Column(name = "trial_ends_at")
    private Instant trialEndsAt;

    // ── Plan limits ──────────────────────────────────────────

    public int getMaxAgents() {
        return switch (subscriptionPlan) {
            case STARTER  -> 2;
            case GROWTH   -> 8;
            case BUSINESS -> 25;
            case ENTERPRISE, TRIAL -> Integer.MAX_VALUE;
        };
    }

    public int getMaxWhatsAppNumbers() {
        return switch (subscriptionPlan) {
            case STARTER  -> 1;
            case GROWTH   -> 3;
            case BUSINESS -> 10;
            case ENTERPRISE, TRIAL -> Integer.MAX_VALUE;
        };
    }

    public int getMonthlyMessageLimit() {
        return switch (subscriptionPlan) {
            case STARTER  -> 1_000;
            case GROWTH   -> 50_000;
            case BUSINESS -> 500_000;
            case ENTERPRISE, TRIAL -> Integer.MAX_VALUE;
        };
    }

    public boolean isActive() {
        return subscriptionStatus == SubscriptionStatus.ACTIVE ||
               subscriptionStatus == SubscriptionStatus.TRIAL ||
               subscriptionStatus == SubscriptionStatus.GRACE_PERIOD;
    }

    public boolean hasFeature(String featureKey) {
        return switch (featureKey) {
            case "api_access"         -> subscriptionPlan == SubscriptionPlan.BUSINESS
                                         || subscriptionPlan == SubscriptionPlan.ENTERPRISE;
            case "advanced_analytics" -> subscriptionPlan != SubscriptionPlan.STARTER
                                         && subscriptionPlan != SubscriptionPlan.TRIAL;
            case "white_label"        -> subscriptionPlan == SubscriptionPlan.ENTERPRISE;
            default -> true;
        };
    }

    // ── Enums ─────────────────────────────────────────────────

    public enum SubscriptionPlan {
        TRIAL,
        STARTER,    // ₦5,000/month
        GROWTH,     // ₦15,000/month
        BUSINESS,   // ₦35,000/month
        ENTERPRISE  // Custom
    }

    public enum SubscriptionStatus {
        ACTIVE,
        TRIAL,
        GRACE_PERIOD,
        SUSPENDED,
        CANCELLED
    }
}
