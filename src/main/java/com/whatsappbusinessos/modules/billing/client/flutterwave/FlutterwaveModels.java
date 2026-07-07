package com.whatsappbusinessos.modules.billing.client.flutterwave;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Map;

/**
 * Flutterwave API v3 request/response models.
 *
 * Docs: https://developer.flutterwave.com/reference
 *
 * Key concepts:
 *   - All amounts in NGN (not kobo — contrast with Paystack)
 *   - tx_ref: your unique transaction reference (you generate)
 *   - Inline checkout: redirect customer to payment.flutterwave.com
 *   - Plans: recurring payment schedules
 *   - Subscriptions: customers attached to plans
 *   - Payment plans: "daily" | "weekly" | "monthly" | "quarterly" | "yearly"
 *
 * Nigerian payment methods:
 *   - Card (Visa, Mastercard, Verve)
 *   - Bank account (direct debit)
 *   - Bank transfer (virtual account)
 *   - USSD (*737#, *770#, etc.)
 *   - Mobile money
 */
public final class FlutterwaveModels {

    private FlutterwaveModels() {}

    // ═══════════════════════════════════════════════════════════
    // GENERIC RESPONSE WRAPPER
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FlwResponse<T> {
        private String status;              // "success" | "error"
        private String message;
        private T data;

        public boolean isSuccess() { return "success".equals(status); }
    }

    // ═══════════════════════════════════════════════════════════
    // PAYMENT — INITIALISE (standard checkout)
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Builder
    public static class InitiatePaymentRequest {

        @JsonProperty("tx_ref")
        private final String txRef;             // Unique reference you generate

        private final Double amount;            // In NGN (not kobo)
        private final String currency;          // "NGN"

        @JsonProperty("redirect_url")
        private final String redirectUrl;       // After payment, redirect here

        @JsonProperty("payment_options")
        private final String paymentOptions;    // "card,banktransfer,ussd"

        private final CustomerInfo customer;
        private final Customizations customizations;
        private final Map<String, Object> meta;

        @JsonProperty("payment_plan")          // Optional: attach to payment plan
        private final String paymentPlan;

        @Getter @Builder
        public static class CustomerInfo {
            private final String email;
            private final String name;
            private final String phonenumber;
        }

        @Getter @Builder
        public static class Customizations {
            private final String title;
            private final String description;
            private final String logo;
        }
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class InitiatePaymentData {
        private String link;                    // Checkout URL to redirect customer
    }

    // ═══════════════════════════════════════════════════════════
    // TRANSACTION — VERIFY
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class VerifyTransactionData {
        private Long id;

        @JsonProperty("tx_ref")
        private String txRef;

        @JsonProperty("flw_ref")
        private String flwRef;                  // Flutterwave's own reference

        private String status;                  // "successful" | "failed" | "pending"
        private Double amount;
        private String currency;

        @JsonProperty("charged_amount")
        private Double chargedAmount;

        @JsonProperty("payment_type")
        private String paymentType;             // "card", "bank_transfer", etc.

        private FlwCustomerData customer;

        @JsonProperty("card")
        private FlwCardData card;

        @JsonProperty("created_at")
        private String createdAt;

        @JsonProperty("payment_plan")
        private String paymentPlan;

        public boolean isSuccessful() { return "successful".equals(status); }
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FlwCustomerData {
        private Long id;
        private String email;
        private String name;

        @JsonProperty("phone_number")
        private String phoneNumber;

        @JsonProperty("customer_token")
        private String customerToken;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FlwCardData {
        @JsonProperty("first_6digits")
        private String first6digits;

        @JsonProperty("last_4digits")
        private String last4digits;

        private String issuer;
        private String country;
        private String type;
        private String expiry;
    }

    // ═══════════════════════════════════════════════════════════
    // PAYMENT PLANS (recurring)
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Builder
    public static class CreatePaymentPlanRequest {
        private final Double amount;            // In NGN
        private final String name;
        private final String interval;          // "monthly" | "quarterly" | "yearly"
        private final Integer duration;         // Number of times to charge (0 = indefinite)
        private final String currency;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FlwPaymentPlan {
        private Long id;
        private String name;
        private Double amount;
        private String interval;
        private String status;                  // "active" | "cancelled"
        private String currency;

        @JsonProperty("plan_token")
        private String planToken;               // Attach to payment initialisation
    }

    // ═══════════════════════════════════════════════════════════
    // SUBSCRIPTIONS
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FlwSubscription {
        private Long id;
        private String status;                  // "active" | "cancelled" | "completed"
        private Double amount;
        private FlwCustomerData customer;
        private FlwPaymentPlan plan;

        @JsonProperty("next_renewal")
        private String nextRenewal;

        @JsonProperty("created_at")
        private String createdAt;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FlwSubscriptionList {
        private List<FlwSubscription> data;
        private FlwMeta meta;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FlwMeta {
        @JsonProperty("page_info")
        private FlwPageInfo pageInfo;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FlwPageInfo {
        private Integer total;

        @JsonProperty("current_page")
        private Integer currentPage;

        @JsonProperty("total_pages")
        private Integer totalPages;
    }

    // ═══════════════════════════════════════════════════════════
    // WEBHOOK EVENTS
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FlwWebhookEvent {
        private String event;
        private Map<String, Object> data;

        // Flutterwave event type constants
        public static final String CHARGE_COMPLETED     = "charge.completed";
        public static final String TRANSFER_COMPLETED   = "transfer.completed";
        public static final String SUBSCRIPTION_CANCELLED = "subscription.cancelled";
        public static final String PAYMENT_PLAN_CREATED = "payment.plan.created";
    }
}
