package com.whatsappbusinessos.modules.billing.client.flutterwave;

import com.whatsappbusinessos.config.AppProperties;
import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveModels.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * HTTP client for Flutterwave API v3.
 *
 * Base URL:    https://api.flutterwave.com/v3
 * Auth:        Authorization: Bearer FLWSECK_xxx  (secret key)
 * Docs:        https://developer.flutterwave.com/reference
 *
 * Notable differences from Paystack:
 *   - Amounts in NGN (not kobo)
 *   - "tx_ref" not "reference" for transaction IDs
 *   - Status "successful" not "success"
 *   - Webhook signed with "verif-hash" header (custom hash, not HMAC)
 *   - Payment plans use "plan_token" not "plan_code"
 */
@Slf4j
@Component
public class FlutterwaveClient {

    private static final String BASE_URL = "https://api.flutterwave.com/v3";

    private final WebClient webClient;
    private final AppProperties appProperties;

    public FlutterwaveClient(@Qualifier("bspWebClient") WebClient base,
                             AppProperties appProperties) {
        this.appProperties = appProperties;
        this.webClient = base.mutate()
                .baseUrl(BASE_URL)
                .defaultHeader("Authorization",
                        "Bearer " + appProperties.getBilling().getFlutterwaveSecretKey())
                .build();
        log.info("[Flutterwave] Client initialised — base: {}", BASE_URL);
    }

    // ── Payments ──────────────────────────────────────────────

    /**
     * Initiate a payment — returns checkout URL to redirect customer.
     *
     * POST /payments
     */
    public FlwResponse<InitiatePaymentData> initiatePayment(
            InitiatePaymentRequest request) {

        log.info("[Flutterwave] Initiating payment: email={}, amount={}",
                request.getCustomer() != null ? request.getCustomer().getEmail() : "?",
                request.getAmount());

        return post("/payments", request,
                new ParameterizedTypeReference<>() {});
    }

    /**
     * Verify a transaction by its Flutterwave transaction ID.
     *
     * GET /transactions/:id/verify
     */
    public FlwResponse<VerifyTransactionData> verifyTransaction(Long transactionId) {
        log.info("[Flutterwave] Verifying transaction: id={}", transactionId);
        return get("/transactions/" + transactionId + "/verify",
                new ParameterizedTypeReference<>() {});
    }

    /**
     * Verify by tx_ref (your reference) — useful in webhook processing.
     *
     * GET /transactions?tx_ref=:ref
     */
    public FlwResponse<List<VerifyTransactionData>> verifyByTxRef(String txRef) {
        log.info("[Flutterwave] Verifying by tx_ref: {}", txRef);
        return get("/transactions?tx_ref=" + encode(txRef),
                new ParameterizedTypeReference<>() {});
    }

    // ── Payment Plans ─────────────────────────────────────────

    /**
     * Create a recurring payment plan.
     *
     * POST /payment-plans
     */
    public FlwResponse<FlwPaymentPlan> createPaymentPlan(
            CreatePaymentPlanRequest request) {

        log.info("[Flutterwave] Creating payment plan: name={}, amount={}",
                request.getName(), request.getAmount());

        return post("/payment-plans", request,
                new ParameterizedTypeReference<>() {});
    }

    /**
     * List all payment plans.
     *
     * GET /payment-plans
     */
    public FlwResponse<List<FlwPaymentPlan>> listPaymentPlans() {
        return get("/payment-plans", new ParameterizedTypeReference<>() {});
    }

    /**
     * Fetch a single payment plan by ID.
     *
     * GET /payment-plans/:id
     */
    public FlwResponse<FlwPaymentPlan> fetchPaymentPlan(Long planId) {
        return get("/payment-plans/" + planId, new ParameterizedTypeReference<>() {});
    }

    /**
     * Cancel a payment plan — stops all future renewals for all subscribers.
     *
     * PUT /payment-plans/:id/cancel
     */
    public FlwResponse<FlwPaymentPlan> cancelPaymentPlan(Long planId) {
        log.info("[Flutterwave] Cancelling payment plan: id={}", planId);
        return put("/payment-plans/" + planId + "/cancel", null,
                new ParameterizedTypeReference<>() {});
    }

    // ── Subscriptions ─────────────────────────────────────────

    /**
     * List subscriptions for a payment plan.
     *
     * GET /subscriptions?plan=:planId
     */
    public FlwResponse<FlwSubscriptionList> listSubscriptions(Long planId) {
        String path = planId != null
                ? "/subscriptions?plan=" + planId
                : "/subscriptions";
        return get(path, new ParameterizedTypeReference<>() {});
    }

    /**
     * Fetch a specific subscription by ID.
     *
     * GET /subscriptions/:id
     */
    public FlwResponse<FlwSubscription> fetchSubscription(Long subscriptionId) {
        return get("/subscriptions/" + subscriptionId,
                new ParameterizedTypeReference<>() {});
    }

    /**
     * Activate a cancelled subscription.
     *
     * PUT /subscriptions/:id/activate
     */
    public FlwResponse<FlwSubscription> activateSubscription(Long subscriptionId) {
        log.info("[Flutterwave] Activating subscription: id={}", subscriptionId);
        return put("/subscriptions/" + subscriptionId + "/activate", null,
                new ParameterizedTypeReference<>() {});
    }

    /**
     * Cancel a subscription.
     *
     * PUT /subscriptions/:id/cancel
     */
    public FlwResponse<FlwSubscription> cancelSubscription(Long subscriptionId) {
        log.info("[Flutterwave] Cancelling subscription: id={}", subscriptionId);
        return put("/subscriptions/" + subscriptionId + "/cancel", null,
                new ParameterizedTypeReference<>() {});
    }

    // ── Webhook Validation ────────────────────────────────────

    /**
     * Validates Flutterwave webhook via "verif-hash" header comparison.
     *
     * Flutterwave uses a SIMPLE HASH (not HMAC) — it compares the header value
     * directly against your secret hash configured in the Flutterwave dashboard.
     *
     * Setup: Dashboard → API Settings → Webhook → Secret Hash
     * Set the same value as FLUTTERWAVE_SECRET_KEY in your .env.
     *
     * NOTE: This is significantly weaker than HMAC — any party knowing the secret
     * can forge a valid header. Use IP whitelisting as an additional layer:
     * Flutterwave IPs: https://developer.flutterwave.com/docs/integration-guides/webhooks
     */
    public boolean validateWebhookSignature(String verifHashHeader) {
        if (verifHashHeader == null || verifHashHeader.isBlank()) {
            log.warn("[Flutterwave] Missing verif-hash header");
            return false;
        }

        String expectedHash = appProperties.getBilling().getFlutterwaveSecretKey();
        // Use constant-time comparison to prevent timing attacks
        boolean valid = constantTimeEquals(expectedHash, verifHashHeader);
        if (!valid) {
            log.warn("[Flutterwave] verif-hash mismatch — rejecting webhook");
        }
        return valid;
    }

    // ── Private helpers ───────────────────────────────────────

    private <T> T post(String path, Object body,
                        ParameterizedTypeReference<T> responseType) {
        return webClient.post()
                .uri(path)
                .bodyValue(body != null ? body : "")
                .retrieve()
                .onStatus(HttpStatusCode::isError, res ->
                        res.bodyToMono(String.class).map(errorBody -> {
                            log.error("[Flutterwave] HTTP {} on {}: {}",
                                    res.statusCode(), path, errorBody);
                            return new FlutterwaveApiException(
                                    "Flutterwave error: " + errorBody,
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
                            log.error("[Flutterwave] HTTP {} on {}: {}",
                                    res.statusCode(), path, errorBody);
                            return new FlutterwaveApiException(
                                    "Flutterwave error: " + errorBody,
                                    res.statusCode().value());
                        }))
                .bodyToMono(responseType)
                .block();
    }

    private <T> T put(String path, Object body,
                       ParameterizedTypeReference<T> responseType) {
        var request = body != null
                ? webClient.put().uri(path).bodyValue(body)
                : webClient.put().uri(path);
        return request.retrieve()
                .onStatus(HttpStatusCode::isError, res ->
                        res.bodyToMono(String.class).map(errorBody ->
                                new FlutterwaveApiException("Flutterwave error: " + errorBody,
                                        res.statusCode().value())))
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

    public static class FlutterwaveApiException extends RuntimeException {
        private final int httpStatus;
        public FlutterwaveApiException(String message, int httpStatus) {
            super(message);
            this.httpStatus = httpStatus;
        }
        public int getHttpStatus() { return httpStatus; }
    }
}
