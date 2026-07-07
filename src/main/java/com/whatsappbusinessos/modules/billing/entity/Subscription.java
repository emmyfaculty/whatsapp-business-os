package com.whatsappbusinessos.modules.billing.entity;

import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Subscription — billing state for one organisation.
 *
 * One-to-one with Organisation. This is the source of truth for:
 *   - Which plan the org is on
 *   - Whether they are in trial, active, grace period, or suspended
 *   - External provider IDs (Paystack or Flutterwave)
 *   - Current billing period dates
 *
 * Billing lifecycle:
 *   TRIAL (14 days) → ACTIVE (paid) → GRACE_PERIOD (7 days on failure) → SUSPENDED
 *   SUSPENDED → ACTIVE (on payment)
 *   ACTIVE → CANCELLED (explicit cancel)
 *
 * The active payment provider is tracked via activeProvider.
 * Only one provider is active at a time — switching is supported.
 */
@Entity
@Table(name = "subscriptions")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Subscription {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organisation_id", nullable = false, unique = true)
    private Organisation organisation;

    @Enumerated(EnumType.STRING)
    @Column(name = "plan", nullable = false, length = 20)
    @Builder.Default
    private Organisation.SubscriptionPlan plan = Organisation.SubscriptionPlan.TRIAL;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Organisation.SubscriptionStatus status = Organisation.SubscriptionStatus.TRIAL;

    /** Which provider is currently handling payments */
    @Enumerated(EnumType.STRING)
    @Column(name = "active_provider", length = 20)
    private PaymentProvider activeProvider;

    // ── Billing period ────────────────────────────────────────
    @Column(name = "current_period_start")
    private Instant currentPeriodStart;

    @Column(name = "current_period_end")
    private Instant currentPeriodEnd;

    @Column(name = "trial_ends_at")
    private Instant trialEndsAt;

    @Column(name = "grace_period_ends_at")
    private Instant gracePeriodEndsAt;

    // ── Paystack ──────────────────────────────────────────────
    @Column(name = "paystack_customer_id", length = 100)
    private String paystackCustomerId;          // CUS_xxx

    @Column(name = "paystack_subscription_id", length = 100)
    private String paystackSubscriptionId;      // SUB_xxx

    @Column(name = "paystack_subscription_code", length = 100)
    private String paystackSubscriptionCode;    // SUB_xxx (used for disable/enable)

    @Column(name = "paystack_email_token", length = 100)
    private String paystackEmailToken;          // For subscription management link

    @Column(name = "paystack_plan_code", length = 50)
    private String paystackPlanCode;            // PLN_xxx

    @Column(name = "paystack_authorization_code", length = 100)
    private String paystackAuthorizationCode;   // AUTH_xxx (for charge retry)

    // ── Flutterwave ───────────────────────────────────────────
    @Column(name = "flutterwave_plan_id", length = 100)
    private String flutterwavePlanId;

    @Column(name = "flutterwave_subscription_id", length = 100)
    private String flutterwaveSubscriptionId;

    @Column(name = "flutterwave_customer_id", length = 100)
    private String flutterwaveCustomerId;

    @Column(name = "flutterwave_tx_ref", length = 150)
    private String flutterwaveTxRef;            // Last transaction reference

    // ── Audit ─────────────────────────────────────────────────
    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void onUpdate() { this.updatedAt = Instant.now(); }

    // ── Business logic ────────────────────────────────────────

    public boolean isActive() {
        return status == Organisation.SubscriptionStatus.ACTIVE
            || status == Organisation.SubscriptionStatus.TRIAL
            || status == Organisation.SubscriptionStatus.GRACE_PERIOD;
    }

    public boolean isTrial() {
        return status == Organisation.SubscriptionStatus.TRIAL
            && trialEndsAt != null
            && Instant.now().isBefore(trialEndsAt);
    }

    public boolean isTrialExpired() {
        return status == Organisation.SubscriptionStatus.TRIAL
            && trialEndsAt != null
            && Instant.now().isAfter(trialEndsAt);
    }

    public boolean isInGracePeriod() {
        return status == Organisation.SubscriptionStatus.GRACE_PERIOD
            && gracePeriodEndsAt != null
            && Instant.now().isBefore(gracePeriodEndsAt);
    }

    public boolean isGracePeriodExpired() {
        return status == Organisation.SubscriptionStatus.GRACE_PERIOD
            && gracePeriodEndsAt != null
            && Instant.now().isAfter(gracePeriodEndsAt);
    }

    public enum PaymentProvider {
        PAYSTACK,
        FLUTTERWAVE
    }
}
