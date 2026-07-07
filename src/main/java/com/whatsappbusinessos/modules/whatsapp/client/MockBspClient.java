package com.whatsappbusinessos.modules.whatsapp.client;

import com.whatsappbusinessos.config.AppProperties;
import com.whatsappbusinessos.common.exception.WbosExceptions.WebhookValidationException;
import com.whatsappbusinessos.modules.whatsapp.dto.WhatsAppDtos.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Mock BSP client for local development and integration tests.
 *
 * Activated when: app.whatsapp.bsp-provider=mock (default in development)
 *
 * Simulates message sending without hitting a real WhatsApp API.
 * Logs all "sent" messages to the console for inspection.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.whatsapp.bsp-provider", havingValue = "mock", matchIfMissing = true)
public class MockBspClient implements WhatsAppBspClient {

    private final AppProperties appProperties;

    @Override
    public SendMessageResponse sendTextMessage(SendTextRequest request) {
        String mockMessageId = "mock_msg_" + UUID.randomUUID().toString().substring(0, 8);
        log.info("[MOCK BSP] Sending TEXT to {} via number {}: '{}'",
                request.getRecipientPhone(), request.getPhoneNumberId(), request.getMessage());

        return SendMessageResponse.builder()
                .bspMessageId(mockMessageId)
                .waMessageId("wamid." + UUID.randomUUID())
                .status("sent")
                .build();
    }

    @Override
    public SendMessageResponse sendMediaMessage(SendMediaRequest request) {
        String mockMessageId = "mock_msg_" + UUID.randomUUID().toString().substring(0, 8);
        log.info("[MOCK BSP] Sending {} MEDIA to {}: url={}",
                request.getMediaType(), request.getRecipientPhone(), request.getMediaUrl());

        return SendMessageResponse.builder()
                .bspMessageId(mockMessageId)
                .waMessageId("wamid." + UUID.randomUUID())
                .status("sent")
                .build();
    }

    @Override
    public SendMessageResponse sendListMessage(SendListRequest request) {
        log.info("[MOCK BSP] Sending LIST MESSAGE to {}", request.getRecipientPhone());
        return buildSuccessResponse();
    }

    @Override
    public SendMessageResponse sendButtonMessage(SendButtonRequest request) {
        log.info("[MOCK BSP] Sending BUTTON MESSAGE to {}", request.getRecipientPhone());
        return buildSuccessResponse();
    }

    @Override
    public SendMessageResponse sendTemplateMessage(SendTemplateRequest request) {
        log.info("[MOCK BSP] Sending TEMPLATE '{}' to {}", request.getTemplateName(), request.getRecipientPhone());
        return buildSuccessResponse();
    }

    @Override
    public void markMessageRead(String phoneNumberId, String messageId) {
        log.info("[MOCK BSP] Marking message {} as read", messageId);
    }

    @Override
    public List<MessageTemplate> getApprovedTemplates(String phoneNumberId) {
        log.info("[MOCK BSP] Returning mock approved templates for {}", phoneNumberId);

        MessageTemplate template = new MessageTemplate();
        template.setId("mock_template_001");
        template.setName("hello_world");
        template.setStatus("APPROVED");
        template.setCategory("UTILITY");
        template.setLanguage("en_US");

        return List.of(template);
    }

    @Override
    public boolean validateWebhookSignature(byte[] payload, String signature) {
        // In mock mode, accept all webhooks (for testing)
        log.debug("[MOCK BSP] Webhook signature validation bypassed in mock mode");
        return true;
    }

    @Override
    public String verifyWebhookChallenge(String mode, String challenge, String verifyToken) {
        String expectedToken = appProperties.getWhatsapp().getWebhookVerifyToken();

        if (!"subscribe".equals(mode)) {
            throw new WebhookValidationException("hub.mode is not 'subscribe'");
        }

        if (!expectedToken.equals(verifyToken)) {
            throw new WebhookValidationException("Verify token mismatch");
        }

        log.info("[MOCK BSP] Webhook challenge verified");
        return challenge;
    }

    private SendMessageResponse buildSuccessResponse() {
        return SendMessageResponse.builder()
                .bspMessageId("mock_msg_" + UUID.randomUUID().toString().substring(0, 8))
                .waMessageId("wamid." + UUID.randomUUID())
                .status("sent")
                .build();
    }
}
