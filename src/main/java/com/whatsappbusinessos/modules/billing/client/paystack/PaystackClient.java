package com.whatsappbusinessos.modules.billing.client.paystack;

import com.whatsappbusinessos.config.AppProperties;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackModels.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * HTTP client for the Paystack REST API v1.
 *
 * Base URL:    https://api.paystack.co
 * Auth:        Authorization: Bearer sk_live_xxx  (secret key)
 * Docs:        https://paystack.com/docs/api/
 *
 * All amounts handled in KOBO (smallest unit).
 * Converts automatically to/from NGN in service layer.
 *
 * Error handling:
 *   - Non-2xx responses throw PaystackApiException
 *   - Network timeouts bubble as BillingException
 */
@Slf4j
@Component
public class PaystackClient {

    private static final String BASE_URL      = "https://api.paystack.co";
    private static final String HMAC_ALGO     = "HmacSHA512";

    private final WebClient webClient;
    private final AppProperties appProperties;

    public PaystackClient(@Qualifier("bspWebClient") WebClient base,
                          AppProperties appProperties) {
        this.appProperties = appProperties;
        this.webClient = base.mutate()
                .baseUrl(BASE_URL)
                .defaultHeader("Authorization",
                        "Bearer " + appProperties.getBilling().getPaystackSecretKey())
                .build();
        log.info("[Paystack] Client initialised — base: {}", BASE_URL);
    }

    // ── Transactions ──────────────────────────────────────────

    /**
     * Initialise a transaction — returns the checkout URL to redirect the customer.
     *
     * POST /transaction/initialize
     */
    public PaystackResponse<InitialiseTransactionData> initialiseTransaction(
            InitialiseTransactionRequest request) {

        log.info("[Paystack] Initialising transaction: email={}, amount={}",
                request.getEmail(), request.getAmount());

        return post("/transaction/initialize", request,
                new ParameterizedTypeReference<>() {});
    }

    /**
     * Verify a transaction by reference.
     *
     * GET /transaction/verify/:reference
     */
    public PaystackResponse<VerifyTransactionData> verifyTransaction(String reference) {
        log.info("[Paystack] Verifying transaction: reference={}", reference);

        return get("/transaction/verify/" + encode(reference),
                new ParameterizedTypeReference<>() {});
    }

    /**
     * Charge a customer's saved authorization (for retry on failed recurring).
     *
     * POST /transaction/charge_authorization
     */
    public PaystackResponse<VerifyTransactionData> chargeAuthorization(
            ChargeAuthorizationRequest request) {

        log.info("[Paystack] Charging authorization: email={}, amount={}",
                request.getEmail(), request.getAmount());

        return post("/transaction/charge_authorization", request,
                new ParameterizedTypeReference<>() {});
    }

    // ── Customers ─────────────────────────────────────────────

    /**
     * Create or fetch a Paystack customer.
     *
     * POST /customer
     */
    public PaystackResponse<PaystackCustomerData> createCustomer(
            CreateCustomerRequest request) {

        log.info("[Paystack] Creating customer: email={}", request.getEmail());

        return post("/customer", request,
                new ParameterizedTypeReference<>() {});
    }

    /**
     * Fetch customer by email or customer code.
     *
     * GET /customer/:email_or_code
     */
    public PaystackResponse<PaystackCustomerData> fetchCustomer(String emailOrCode) {
        return get("/customer/" + encode(emailOrCode),
                new ParameterizedTypeReference<>() {});
    }

    // ── Plans ─────────────────────────────────────────────────

    /**
     * Create a recurring billing plan.
     *
     * POST /plan
     */
    public PaystackResponse<PlanData> createPlan(CreatePlanRequest request) {
        log.info("[Paystack] Creating plan: name={}, amount={}", request.getName(), request.getAmount());
        return post("/plan", request, new ParameterizedTypeReference<>() {});
    }

    /**
     * List all plans — used to find existing plan codes on startup.
     *
     * GET /plan
     */
    public PaystackResponse<java.util.List<PlanData>> listPlans() {
        return get("/plan", new ParameterizedTypeReference<>() {});
    }

    /**
     * Fetch a single plan by code.
     *
     * GET /plan/:plan_code
     */
    public PaystackResponse<PlanData> fetchPlan(String planCode) {
        return get("/plan/" + encode(planCode), new ParameterizedTypeReference<>() {});
    }

    // ── Subscriptions ─────────────────────────────────────────

    /**
     * Create a subscription for a customer on a plan.
     *
     * POST /subscription
     */
    public PaystackResponse<PaystackSubscriptionData> createSubscription(
            CreateSubscriptionRequest request) {

        log.info("[Paystack] Creating subscription: customer={}, plan={}",
                request.getCustomer(), request.getPlan());

        return post("/subscription", request,
                new ParameterizedTypeReference<>() {});
    }

    /**
     * Fetch subscription by code.
     *
     * GET /subscription/:code
     */
    public PaystackResponse<PaystackSubscriptionData> fetchSubscription(String subscriptionCode) {
        return get("/subscription/" + encode(subscriptionCode),
                new ParameterizedTypeReference<>() {});
    }

    /**
     * Disable (cancel) a subscription — stops future renewals.
     *
     * POST /subscription/disable
     */
    public PaystackResponse<String> disableSubscription(String subscriptionCode,
                                                         String emailToken) {
        log.info("[Paystack] Disabling subscription: code={}", subscriptionCode);

        var body = java.util.Map.of("code", subscriptionCode, "token", emailToken);
        return post("/subscription/disable", body,
                new ParameterizedTypeReference<>() {});
    }

    /**
     * Enable (reactivate) a previously disabled subscription.
     *
     * POST /subscription/enable
     */
    public PaystackResponse<String> enableSubscription(String subscriptionCode,
                                                        String emailToken) {
        log.info("[Paystack] Enabling subscription: code={}", subscriptionCode);

        var body = java.util.Map.of("code", subscriptionCode, "token", emailToken);
        return post("/subscription/enable", body,
                new ParameterizedTypeReference<>() {});
    }

    /**
     * Generate a subscription management link (customer self-service cancel/update).
     *
     * GET /subscription/:code/manage/link
     */
    public PaystackResponse<java.util.Map<String, String>> generateManageLink(
            String subscriptionCode) {

        return get("/subscription/" + encode(subscriptionCode) + "/manage/link",
                new ParameterizedTypeReference<>() {});
    }

    // ── Webhook Signature Validation ─────────────────────────

    /**
     * Validates Paystack webhook using HMAC-SHA512.
     *
     * Paystack signs every webhook with your SECRET KEY (not a separate webhook secret).
     * Header: x-paystack-signature: <hex_digest>
     *
     * Docs: https://paystack.com/docs/payments/webhooks/#ip-whitelisting
     */
    public boolean validateWebhookSignature(byte[] payload, String signatureHeader) {
        if (signatureHeader == null || signatureHeader.isBlank()) {
            log.warn("[Paystack] Missing x-paystack-signature header");
            return false;
        }

        try {
            Mac mac = Mac.getInstance(HMAC_ALGO);
            mac.init(new SecretKeySpec(
                    appProperties.getBilling().getPaystackSecretKey()
                            .getBytes(StandardCharsets.UTF_8),
                    HMAC_ALGO));

            byte[] computed = mac.doFinal(payload);

            // Convert to hex
            StringBuilder sb = new StringBuilder();
            for (byte b : computed) sb.append(String.format("%02x", b));
            String computedHex = sb.toString();

            boolean valid = constantTimeEquals(computedHex, signatureHeader);
            if (!valid) {
                log.warn("[Paystack] Webhook signature mismatch — rejecting event");
            }
            return valid;

        } catch (Exception e) {
            log.error("[Paystack] HMAC validation error: {}", e.getMessage());
            return false;
        }
    }

    // ── Private helpers ───────────────────────────────────────

    private <T> T post(String path, Object body,
                        ParameterizedTypeReference<T> responseType) {
        return webClient.post()
                .uri(path)
                .bodyValue(body)
                .retrieve()
                .onStatus(HttpStatusCode::isError, res ->
                        res.bodyToMono(String.class).map(errorBody -> {
                            log.error("[Paystack] HTTP {} on {}: {}", res.statusCode(), path, errorBody);
                            return new PaystackApiException(
                                    "Paystack error on " + path + ": " + errorBody,
                                    res.statusCode().value());
                        }))
                .bodyToMono(responseType)
                .block();
    }

    private <T> T get(String path, ParameterizedTypeReference<T> responseType) {
        return webClient.get()
                .uri(path)
                .retrieve()
                .onStatus(HttpStatusCode::isError, res ->
                        res.bodyToMono(String.class).map(errorBody -> {
                            log.error("[Paystack] HTTP {} on {}: {}", res.statusCode(), path, errorBody);
                            return new PaystackApiException(
                                    "Paystack error on " + path + ": " + errorBody,
                                    res.statusCode().value());
                        }))
                .bodyToMono(responseType)
                .block();
    }

    private String encode(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) return false;
        int result = 0;
        for (int i = 0; i < a.length(); i++) {
            result |= a.charAt(i) ^ b.charAt(i);
        }
        return result == 0;
    }

    // ── Typed exception ───────────────────────────────────────

    public static class PaystackApiException extends RuntimeException {
        private final int httpStatus;
        public PaystackApiException(String message, int httpStatus) {
            super(message);
            this.httpStatus = httpStatus;
        }
        public int getHttpStatus() { return httpStatus; }
    }
}
