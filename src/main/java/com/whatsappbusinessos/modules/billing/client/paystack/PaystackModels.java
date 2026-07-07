package com.whatsappbusinessos.modules.billing.client.paystack;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Map;

/**
 * Paystack API v1 request/response models.
 *
 * Docs: https://paystack.com/docs/api/
 *
 * Key concepts:
 *   - All amounts are in KOBO (₦1 = 100 kobo)
 *   - Transactions: one-off payment
 *   - Subscriptions: recurring billing tied to a Plan
 *   - Customers: uniquely identified by email
 *   - Plans: recurring billing templates (PLN_xxx)
 *   - Authorization: saved card token (AUTH_xxx) for future charges
 *
 * Nigerian-specific:
 *   - Supports NGN currency natively
 *   - Bank transfer, USSD, card, QR payment channels
 *   - Mobile money: MTN, Airtel, Glo, 9mobile
 */
public final class PaystackModels {

    private PaystackModels() {}

    // ═══════════════════════════════════════════════════════════
    // GENERIC RESPONSE WRAPPER
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PaystackResponse<T> {
        private boolean status;
        private String message;
        private T data;

        public boolean isSuccess() { return status; }
    }

    // ═══════════════════════════════════════════════════════════
    // TRANSACTION — INITIALISE
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Builder
    public static class InitialiseTransactionRequest {
        private final String email;
        private final Long amount;            // In kobo
        private final String currency;
        private final String reference;       // Unique reference you generate
        private final String callback_url;
        private final String plan;            // Plan code for subscription init
        private final Map<String, Object> metadata;
        private final List<String> channels;  // ["card", "bank", "ussd", "bank_transfer"]
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class InitialiseTransactionData {
        @JsonProperty("authorization_url")
        private String authorizationUrl;       // Redirect customer here

        @JsonProperty("access_code")
        private String accessCode;

        private String reference;
    }

    // ═══════════════════════════════════════════════════════════
    // TRANSACTION — VERIFY
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class VerifyTransactionData {
        private String reference;
        private String status;                // "success" | "failed" | "abandoned"
        private Long amount;                  // In kobo
        private String currency;

        @JsonProperty("paid_at")
        private String paidAt;

        private PaystackCustomerData customer;
        private PaystackAuthorizationData authorization;
        private PaystackSubscriptionData subscription;
        private Map<String, Object> metadata;

        @JsonProperty("gateway_response")
        private String gatewayResponse;

        @JsonProperty("ip_address")
        private String ipAddress;

        public boolean isSuccessful() { return "success".equals(status); }
    }

    // ═══════════════════════════════════════════════════════════
    // CUSTOMER
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PaystackCustomerData {
        private Long id;

        @JsonProperty("customer_code")
        private String customerCode;          // CUS_xxx

        private String email;

        @JsonProperty("first_name")
        private String firstName;

        @JsonProperty("last_name")
        private String lastName;

        private String phone;
    }

    @Getter
    @Builder
    public static class CreateCustomerRequest {
        private final String email;

        @JsonProperty("first_name")
        private final String firstName;

        @JsonProperty("last_name")
        private final String lastName;

        private final String phone;
    }

    // ═══════════════════════════════════════════════════════════
    // AUTHORIZATION (saved card)
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PaystackAuthorizationData {
        @JsonProperty("authorization_code")
        private String authorizationCode;     // AUTH_xxx — use for future charges

        @JsonProperty("card_type")
        private String cardType;

        private String last4;
        private String bank;

        @JsonProperty("exp_month")
        private String expMonth;

        @JsonProperty("exp_year")
        private String expYear;

        private String brand;                 // "visa" | "mastercard" | "verve"

        private boolean reusable;
    }

    // ═══════════════════════════════════════════════════════════
    // PLAN
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Builder
    public static class CreatePlanRequest {
        private final String name;
        private final Long amount;            // In kobo
        private final String interval;        // "monthly" | "annually" | "weekly"
        private final String currency;
        private final String description;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PlanData {
        private Long id;

        @JsonProperty("plan_code")
        private String planCode;              // PLN_xxx

        private String name;
        private Long amount;
        private String interval;
        private String status;
    }

    // ═══════════════════════════════════════════════════════════
    // SUBSCRIPTION
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Builder
    public static class CreateSubscriptionRequest {
        private final String customer;        // Customer code or email
        private final String plan;            // Plan code

        @JsonProperty("authorization")
        private final String authorization;   // AUTH_xxx (optional — skips card entry)

        @JsonProperty("start_date")
        private final String startDate;       // ISO 8601
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PaystackSubscriptionData {
        private Long id;

        @JsonProperty("subscription_code")
        private String subscriptionCode;      // SUB_xxx

        @JsonProperty("email_token")
        private String emailToken;            // For self-service management link

        private String status;                // "active" | "non-renewing" | "attention" | "completed" | "cancelled"
        private Long amount;

        @JsonProperty("next_payment_date")
        private String nextPaymentDate;

        @JsonProperty("created_at")
        private String createdAt;

        private PlanData plan;
        private PaystackCustomerData customer;
    }

    @Getter
    @Builder
    public static class ManageSubscriptionRequest {
        private final String code;            // Subscription code
        private final String token;           // Email token
    }

    // ═══════════════════════════════════════════════════════════
    // CHARGE (retry with saved auth)
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Builder
    public static class ChargeAuthorizationRequest {
        private final Long amount;
        private final String email;
        private final String authorization_code;
        private final String reference;
        private final String currency;
    }

    // ═══════════════════════════════════════════════════════════
    // WEBHOOK EVENTS
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PaystackWebhookEvent {
        private String event;                 // "charge.success", "subscription.create", etc.
        private Map<String, Object> data;

        // Parsed data shortcuts for common events
        public String getReference() {
            return data != null ? (String) data.get("reference") : null;
        }

        public String getSubscriptionCode() {
            return data != null ? (String) data.get("subscription_code") : null;
        }

        // Full event type constants
        public static final String CHARGE_SUCCESS          = "charge.success";
        public static final String CHARGE_FAILED           = "charge.failed";
        public static final String SUBSCRIPTION_CREATE     = "subscription.create";
        public static final String SUBSCRIPTION_NOT_RENEW  = "subscription.not_renew";
        public static final String SUBSCRIPTION_DISABLE    = "subscription.disable";
        public static final String INVOICE_CREATE          = "invoice.create";
        public static final String INVOICE_PAYMENT_FAILED  = "invoice.payment_failed";
        public static final String INVOICE_UPDATE          = "invoice.update";
        public static final String REFUND                  = "refund";
    }

    // ═══════════════════════════════════════════════════════════
    // PLANS LIST (for our predefined plans)
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ListPlansData {
        private List<PlanData> data;
        private PaystackMeta meta;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PaystackMeta {
        private Integer total;

        @JsonProperty("skipped")
        private Integer skipped;

        @JsonProperty("per_page")
        private Integer perPage;

        private Integer page;

        @JsonProperty("page_count")
        private Integer pageCount;
    }
}
