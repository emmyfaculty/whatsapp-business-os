package com.whatsappbusinessos.modules.billing.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveClient;
import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveModels.FlwWebhookEvent;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackClient;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackModels.PaystackWebhookEvent;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * BillingWebhookService — validates and dispatches payment provider webhooks.
 *
 * Validates signatures before any processing:
 *   Paystack:     HMAC-SHA512(body, SECRET_KEY) → x-paystack-signature header
 *   Flutterwave:  direct compare of verif-hash header vs FLUTTERWAVE_SECRET_KEY
 *
 * Processing is async to return HTTP 200 instantly.
 *
 * Idempotency is handled in BillingService by checking
 * PaymentTransactionRepository.existsByProviderReference().
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BillingWebhookService {

    private final PaystackClient paystackClient;
    private final FlutterwaveClient flutterwaveClient;
    private final BillingService billingService;
    private final ObjectMapper objectMapper;

    // ── Paystack ──────────────────────────────────────────────

    /**
     * Process a Paystack webhook.
     *
     * @param rawBody          raw request body bytes (for HMAC validation)
     * @param signatureHeader  x-paystack-signature header value
     * @param rawPayload       request body as string (for storage)
     * @return true if accepted (valid signature), false if rejected
     */
    public boolean processPaystackWebhook(byte[] rawBody, String signatureHeader,
                                           String rawPayload) {
        // 1. Validate signature
        if (!paystackClient.validateWebhookSignature(rawBody, signatureHeader)) {
            log.warn("[BillingWebhook] Paystack signature validation failed — rejecting");
            return false;
        }

        // 2. Parse event asynchronously
        processPaystackAsync(rawPayload);
        return true;
    }

    @Async("taskExecutor")
    protected void processPaystackAsync(String rawPayload) {
        try {
            PaystackWebhookEvent event = objectMapper.readValue(rawPayload,
                    PaystackWebhookEvent.class);
            billingService.handlePaystackEvent(event, rawPayload);
        } catch (Exception e) {
            log.error("[BillingWebhook] Error processing Paystack event: {}",
                    e.getMessage(), e);
        }
    }

    // ── Flutterwave ───────────────────────────────────────────

    /**
     * Process a Flutterwave webhook.
     *
     * @param verifHash   verif-hash header value
     * @param rawPayload  request body as string
     * @return true if accepted (valid hash), false if rejected
     */
    public boolean processFlutterwaveWebhook(String verifHash, String rawPayload) {
        // 1. Validate secret hash
        if (!flutterwaveClient.validateWebhookSignature(verifHash)) {
            log.warn("[BillingWebhook] Flutterwave verif-hash mismatch — rejecting");
            return false;
        }

        // 2. Parse and process asynchronously
        processFlutterwaveAsync(rawPayload);
        return true;
    }

    @Async("taskExecutor")
    protected void processFlutterwaveAsync(String rawPayload) {
        try {
            FlwWebhookEvent event = objectMapper.readValue(rawPayload, FlwWebhookEvent.class);
            billingService.handleFlutterwaveEvent(event, rawPayload);
        } catch (Exception e) {
            log.error("[BillingWebhook] Error processing Flutterwave event: {}",
                    e.getMessage(), e);
        }
    }
}
