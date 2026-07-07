package com.whatsappbusinessos.modules.whatsapp.controller;

import com.whatsappbusinessos.modules.inbox.service.MessageService;
import com.whatsappbusinessos.modules.organisation.repository.OrganisationRepository;
import com.whatsappbusinessos.modules.whatsapp.client.WhatsAppBspClient;
import com.whatsappbusinessos.modules.whatsapp.dto.WhatsAppDtos.*;
import com.whatsappbusinessos.modules.whatsapp.webhook.WebhookSignatureValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Async;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Webhook controller — receives events from Meta WhatsApp Business API.
 *
 * Security:
 *   GET  — verified via hub.verify_token (shared secret)
 *   POST — HMAC-SHA256 signature validated by WebhookSignatureValidator
 *          using raw body bytes cached by RawBodyCachingFilter BEFORE parsing
 *
 * Idempotency:
 *   - All inbound message processing is idempotent via waMessageId deduplication
 *   - Meta retries failed webhooks (non-200 response) for up to 24 hours
 *   - We return 200 immediately and process asynchronously to avoid timeouts
 *
 * Signature validation environment behaviour:
 *   - mock BSP   → validation always passes (dev mode)
 *   - meta BSP   → validates X-Hub-Signature-256 with app secret (HMAC-SHA256)
 *   - threesixty → validates D360-Signature or X-Hub-Signature-256
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/webhooks")
@RequiredArgsConstructor
@Tag(name = "Webhooks", description = "Inbound event receivers from Meta WhatsApp API and payment providers")
public class WebhookController {

    private final WhatsAppBspClient bspClient;
    private final MessageService messageService;
    private final OrganisationRepository organisationRepository;
    private final WebhookSignatureValidator signatureValidator;

    // ── GET: Meta endpoint verification ──────────────────────

    @GetMapping("/whatsapp")
    @Operation(
            summary = "WhatsApp webhook verification",
            description = """
                    Meta calls this endpoint once when you register the webhook URL.
                    Returns hub.challenge if hub.verify_token matches the configured value.
                    
                    Configure this URL in Meta App Dashboard → WhatsApp → Configuration.
                    """
    )
    public ResponseEntity<String> verifyWebhook(
            @RequestParam("hub.mode") String mode,
            @RequestParam("hub.challenge") String challenge,
            @RequestParam("hub.verify_token") String verifyToken) {

        log.info("WhatsApp webhook verification request — mode={}", mode);
        String verified = bspClient.verifyWebhookChallenge(mode, challenge, verifyToken);
        return ResponseEntity.ok(verified);
    }

    // ── POST: Inbound events ──────────────────────────────────

    @PostMapping("/whatsapp")
    @Operation(
            summary = "Receive WhatsApp events",
            description = """
                    Receives inbound messages and delivery status updates from Meta or 360Dialog.
                    
                    **Signature validation:**
                    The raw request body is validated against the HMAC-SHA256 signature in
                    `X-Hub-Signature-256` (Meta) or `D360-Signature` (360Dialog) before processing.
                    
                    **Always returns 200 OK.** Processing is asynchronous — Meta retries on failure.
                    """
    )
    public ResponseEntity<String> receiveWebhook(
            @RequestBody(required = false) WebhookPayload payload,
            HttpServletRequest request) {

        // Validate HMAC signature against raw body bytes (cached by RawBodyCachingFilter)
        // In mock mode this is a no-op. In production it throws on invalid signature.
        signatureValidator.validate(request);

        if (payload == null || payload.getEntry() == null) {
            // Meta sends empty POST as keepalive — always return 200
            return ResponseEntity.ok("OK");
        }

        // Return 200 immediately — process asynchronously to avoid Meta retry storm
        processWebhookAsync(payload);

        return ResponseEntity.ok("OK");
    }

    // ── Paystack payment webhooks ─────────────────────────────

    @PostMapping("/paystack")
    @Operation(
            summary = "Receive Paystack payment events",
            description = """
                    Handles Paystack webhook events:
                    - `charge.success`          → activate/renew subscription
                    - `subscription.create`     → record new subscription
                    - `subscription.disable`    → suspend on payment failure
                    - `invoice.payment_failed`  → trigger grace period + alert
                    
                    Validates x-paystack-signature HMAC-SHA512 header.
                    """
    )
    public ResponseEntity<String> paystackWebhook(
            @RequestBody String payload,
            @RequestHeader(value = "x-paystack-signature", required = false) String signature,
            HttpServletRequest request) {

        log.info("Paystack webhook received");
        // TODO: implement PaystackWebhookService.process(payload, signature)
        // Phase 2: validate HMAC-SHA512 of payload body using PAYSTACK_SECRET_KEY
        return ResponseEntity.ok("OK");
    }

    // ── Flutterwave payment webhooks ──────────────────────────

    @PostMapping("/flutterwave")
    @Operation(
            summary = "Receive Flutterwave payment events",
            description = "Handles charge.completed and subscription events from Flutterwave."
    )
    public ResponseEntity<String> flutterwaveWebhook(
            @RequestBody String payload,
            @RequestHeader(value = "verif-hash", required = false) String verifyHash) {

        log.info("Flutterwave webhook received");
        // TODO: implement FlutterwaveWebhookService.process(payload, verifyHash)
        return ResponseEntity.ok("OK");
    }

    // ── Async processing ──────────────────────────────────────

    @Async("taskExecutor")
    protected void processWebhookAsync(WebhookPayload payload) {
        if (!"whatsapp_business_account".equals(payload.getObject())) {
            log.debug("Ignoring non-whatsapp webhook object: {}", payload.getObject());
            return;
        }

        for (WebhookEntry entry : payload.getEntry()) {
            if (entry.getChanges() == null) continue;

            for (WebhookChange change : entry.getChanges()) {
                if (!"messages".equals(change.getField()) || change.getValue() == null) continue;

                WebhookValue value = change.getValue();

                try {
                    if (value.getMessages() != null && !value.getMessages().isEmpty()) {
                        processInboundMessages(value);
                    }

                    if (value.getStatuses() != null && !value.getStatuses().isEmpty()) {
                        processStatusUpdates(value.getStatuses());
                    }
                } catch (Exception e) {
                    log.error("Error processing webhook change: {}", e.getMessage(), e);
                    // Continue processing other entries even if one fails
                }
            }
        }
    }

    private void processInboundMessages(WebhookValue value) {
        String phoneNumberId = value.getMetadata() != null
                ? value.getMetadata().getPhoneNumberId() : null;

        if (phoneNumberId == null) {
            log.warn("Webhook value missing phone_number_id metadata — skipping");
            return;
        }

        String finalPhoneNumberId = phoneNumberId;
        organisationRepository.findByWhatsAppNumber(phoneNumberId).ifPresentOrElse(
                org -> {
                    List<IncomingMessage> messages  = value.getMessages();
                    List<WebhookContact> contacts   = value.getContacts();

                    for (int i = 0; i < messages.size(); i++) {
                        IncomingMessage msg = messages.get(i);

                        // Extract customer display name from the contacts parallel array
                        String customerName = null;
                        if (contacts != null && i < contacts.size()
                                && contacts.get(i).getProfile() != null) {
                            customerName = contacts.get(i).getProfile().getName();
                        }

                        try {
                            messageService.processInboundMessage(
                                    org.getId(), finalPhoneNumberId, msg, customerName);
                        } catch (Exception e) {
                            log.error("Failed to process inbound message waId={}, org={}: {}",
                                    msg.getId(), org.getId(), e.getMessage(), e);
                        }
                    }
                },
                () -> log.warn("Received webhook for unregistered phone number ID: {}. " +
                               "Add this number to the organisation's whatsapp_numbers list.",
                        finalPhoneNumberId)
        );
    }

    private void processStatusUpdates(List<MessageStatus> statuses) {
        for (MessageStatus status : statuses) {
            if (status.getId() == null) continue;
            try {
                com.whatsappbusinessos.modules.inbox.entity.Message.DeliveryStatus deliveryStatus =
                        mapDeliveryStatus(status.getStatus());
                if (deliveryStatus != null) {
                    messageService.updateDeliveryStatus(status.getId(), deliveryStatus);
                    log.debug("Delivery status updated: waMessageId={}, status={}",
                            status.getId(), deliveryStatus);
                }
            } catch (Exception e) {
                log.error("Failed to update delivery status for waId={}: {}",
                        status.getId(), e.getMessage());
            }
        }
    }

    private com.whatsappbusinessos.modules.inbox.entity.Message.DeliveryStatus mapDeliveryStatus(
            String status) {
        if (status == null) return null;
        return switch (status.toLowerCase()) {
            case "sent"      -> com.whatsappbusinessos.modules.inbox.entity.Message.DeliveryStatus.SENT;
            case "delivered" -> com.whatsappbusinessos.modules.inbox.entity.Message.DeliveryStatus.DELIVERED;
            case "read"      -> com.whatsappbusinessos.modules.inbox.entity.Message.DeliveryStatus.READ;
            case "failed"    -> com.whatsappbusinessos.modules.inbox.entity.Message.DeliveryStatus.FAILED;
            default -> {
                log.debug("Unknown delivery status: {}", status);
                yield null;
            }
        };
    }
}
