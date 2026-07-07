package com.whatsappbusinessos.modules.whatsapp.webhook;

import com.whatsappbusinessos.common.exception.WbosExceptions.WebhookValidationException;
import com.whatsappbusinessos.modules.whatsapp.client.WhatsAppBspClient;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Centralised webhook signature validation.
 *
 * Pulls the cached raw body bytes (set by RawBodyCachingFilter)
 * and the X-Hub-Signature-256 / D360-Signature header, then
 * delegates to the active BSP client's validateWebhookSignature().
 *
 * If validation fails in production, this throws WebhookValidationException
 * which the GlobalExceptionHandler maps to HTTP 422.
 *
 * In development (mock BSP), validation is always bypassed.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookSignatureValidator {

    private final WhatsAppBspClient bspClient;

    /**
     * Validates the incoming webhook request signature.
     *
     * @param request  incoming HTTP request (must have passed RawBodyCachingFilter)
     * @throws WebhookValidationException if signature is missing or invalid
     */
    public void validate(HttpServletRequest request) {
        byte[] rawBody = (byte[]) request.getAttribute(RawBodyCachingFilter.RAW_BODY_ATTRIBUTE);

        if (rawBody == null || rawBody.length == 0) {
            log.debug("Webhook validation skipped — no raw body cached (empty payload)");
            return;
        }

        // Meta Cloud API uses X-Hub-Signature-256
        // 360Dialog uses D360-Signature (and also sends X-Hub-Signature-256 for compat)
        String signature = request.getHeader("X-Hub-Signature-256");
        if (signature == null) {
            signature = request.getHeader("D360-Signature");
        }

        if (!bspClient.validateWebhookSignature(rawBody, signature)) {
            throw new WebhookValidationException(
                    "Request signature validation failed — possible spoofed webhook");
        }

        log.debug("Webhook signature validated successfully");
    }

    /**
     * Non-throwing version — returns false instead of throwing.
     * Use when you want to log-and-continue rather than reject.
     */
    public boolean isValid(HttpServletRequest request) {
        try {
            validate(request);
            return true;
        } catch (WebhookValidationException e) {
            return false;
        }
    }
}
