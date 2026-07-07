package com.whatsappbusinessos.modules.billing.dto;

import com.whatsappbusinessos.modules.billing.entity.PaymentTransaction;
import com.whatsappbusinessos.modules.billing.entity.Subscription;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class BillingDtos {

    private BillingDtos() {}

    // ── Requests ──────────────────────────────────────────────

    @Getter
    @Setter
    @Schema(description = "Initiate a subscription checkout")
    public static class InitiateSubscriptionRequest {

        @NotNull
        @Schema(description = "Plan to subscribe to",
                allowableValues = {"STARTER", "GROWTH", "BUSINESS", "ENTERPRISE"},
                example = "GROWTH")
        private Organisation.SubscriptionPlan plan;

        @NotNull
        @Schema(description = "Payment provider to use",
                allowableValues = {"PAYSTACK", "FLUTTERWAVE"},
                example = "PAYSTACK")
        private Subscription.PaymentProvider provider;

        @Schema(description = "URL to redirect customer after payment",
                example = "https://app.whatsappbusinessos.com/billing/callback")
        private String callbackUrl;
    }

    @Getter
    @Setter
    @Schema(description = "Verify a payment after redirect from provider")
    public static class VerifyPaymentRequest {

        @NotNull
        @Schema(description = "Provider transaction reference returned in callback",
                example = "wbos_1234567890_GROWTH")
        private String reference;

        @NotNull
        @Schema(description = "Payment provider",
                allowableValues = {"PAYSTACK", "FLUTTERWAVE"})
        private Subscription.PaymentProvider provider;
    }

    @Getter
    @Setter
    @Schema(description = "Cancel current subscription")
    public static class CancelSubscriptionRequest {

        @Schema(description = "Reason for cancellation (used for churn analytics)",
                example = "Switching to competitor")
        private String reason;
    }

    // ── Responses ─────────────────────────────────────────────

    @Getter
    @Builder
    @Schema(description = "Plan details with pricing")
    public static class PlanResponse {
        private final Organisation.SubscriptionPlan plan;
        private final String displayName;
        private final Long priceNgn;
        private final String interval;
        private final int maxAgents;
        private final int maxWhatsAppNumbers;
        private final int monthlyMessages;
        private final boolean broadcastEnabled;
        private final boolean apiAccessEnabled;
        private final boolean advancedAnalytics;
        private final String paystackPlanCode;
        private final String flutterwavePlanId;
    }

    @Getter
    @Builder
    @Schema(description = "Checkout session — redirect customer to paymentUrl")
    public static class CheckoutResponse {
        @Schema(description = "Redirect the customer to this URL to complete payment")
        private final String paymentUrl;

        @Schema(description = "Your unique reference for this transaction")
        private final String reference;

        @Schema(description = "Which provider is handling payment")
        private final Subscription.PaymentProvider provider;

        @Schema(description = "Access code (Paystack only)")
        private final String accessCode;
    }

    @Getter
    @Builder
    @Schema(description = "Current subscription state")
    public static class SubscriptionResponse {
        private final UUID id;
        private final Organisation.SubscriptionPlan plan;
        private final String planDisplayName;
        private final Organisation.SubscriptionStatus status;
        private final Subscription.PaymentProvider activeProvider;
        private final Instant currentPeriodStart;
        private final Instant currentPeriodEnd;
        private final Instant trialEndsAt;
        private final Instant gracePeriodEndsAt;
        private final boolean active;
        private final boolean inTrial;
        private final boolean inGracePeriod;
        private final String managementUrl;    // Self-service cancel/update link
    }

    @Getter
    @Builder
    @Schema(description = "Payment transaction record")
    public static class TransactionResponse {
        private final UUID id;
        private final Subscription.PaymentProvider provider;
        private final String providerReference;
        private final PaymentTransaction.TransactionType type;
        private final PaymentTransaction.TransactionStatus status;
        private final BigDecimal amountNgn;
        private final String currency;
        private final Organisation.SubscriptionPlan plan;
        private final String invoiceNumber;
        private final String failureReason;
        private final Instant createdAt;
    }

    @Getter
    @Builder
    @Schema(description = "Billing portal summary — subscription + recent transactions")
    public static class BillingPortalResponse {
        private final SubscriptionResponse subscription;
        private final java.util.List<TransactionResponse> recentTransactions;
        private final java.util.List<PlanResponse> availablePlans;
    }
}
