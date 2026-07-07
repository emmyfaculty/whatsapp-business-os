package com.whatsappbusinessos.modules.whatsapp.client;

import com.whatsappbusinessos.modules.whatsapp.dto.WhatsAppDtos.*;

import java.util.List;

/**
 * BSP (Business Solution Provider) abstraction interface.
 *
 * This interface decouples the platform from any specific WhatsApp API provider.
 * Swap implementations by changing app.whatsapp.bsp-provider in application.yml:
 *
 *   - "mock"        → MockBspClient         (development/testing)
 *   - "threesixty"  → ThreeSixtyBspClient   (360Dialog)
 *   - "twilio"      → TwilioBspClient       (Twilio WhatsApp)
 *   - "interakt"    → InteraktBspClient     (Interakt)
 *
 * All implementations are registered as Spring beans and selected
 * via @ConditionalOnProperty in each class.
 *
 * No business logic should depend on a specific BSP class — only this interface.
 */
public interface WhatsAppBspClient {

    /**
     * Send a text message to a WhatsApp number.
     *
     * @param request  recipient phone, message body, optional context message ID
     * @return         send result with BSP message ID and delivery status
     */
    SendMessageResponse sendTextMessage(SendTextRequest request);

    /**
     * Send a media message (image, video, document, audio).
     */
    SendMessageResponse sendMediaMessage(SendMediaRequest request);

    /**
     * Send an interactive list message (for menus, options).
     */
    SendMessageResponse sendListMessage(SendListRequest request);

    /**
     * Send an interactive reply button message.
     */
    SendMessageResponse sendButtonMessage(SendButtonRequest request);

    /**
     * Send a pre-approved template message (for broadcasts and automated messages).
     */
    SendMessageResponse sendTemplateMessage(SendTemplateRequest request);

    /**
     * Mark a message as read (sends read receipt to customer).
     */
    void markMessageRead(String phoneNumberId, String messageId);

    /**
     * Get list of approved message templates for this phone number.
     */
    List<MessageTemplate> getApprovedTemplates(String phoneNumberId);

    /**
     * Validate incoming webhook signature to confirm the request is from Meta/BSP.
     *
     * @param payload   raw request body bytes
     * @param signature X-Hub-Signature-256 header value
     * @return          true if signature is valid
     */
    boolean validateWebhookSignature(byte[] payload, String signature);

    /**
     * Verify the webhook challenge for Meta's endpoint verification flow.
     *
     * @param mode        hub.mode parameter
     * @param challenge   hub.challenge parameter
     * @param verifyToken hub.verify_token parameter
     * @return            the challenge string if verified, throws exception otherwise
     */
    String verifyWebhookChallenge(String mode, String challenge, String verifyToken);
}
