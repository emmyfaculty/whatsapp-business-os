package com.whatsappbusinessos.modules.whatsapp.client.meta;

import com.whatsappbusinessos.config.AppProperties;
import com.whatsappbusinessos.modules.whatsapp.client.BspApiException;
import com.whatsappbusinessos.modules.whatsapp.client.WhatsAppBspClient;
import com.whatsappbusinessos.modules.whatsapp.client.meta.MetaApiModels.*;
import com.whatsappbusinessos.modules.whatsapp.dto.WhatsAppDtos.*;
import com.whatsappbusinessos.common.exception.WbosExceptions.WebhookValidationException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.codec.binary.Hex;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Meta WhatsApp Cloud API client — direct Graph API integration.
 *
 * Activated when: app.whatsapp.bsp-provider=meta
 *
 * API version: v19.0
 * Base URL:    https://graph.facebook.com/v19.0
 *
 * Authentication:
 *   Bearer token (System User Access Token from Meta Business Suite)
 *   Set via app.whatsapp.api-key in application.yml
 *
 * Per-request URL pattern:
 *   POST https://graph.facebook.com/v19.0/{phone-number-id}/messages
 *
 * Rate limits (approximate):
 *   - 80 messages/second per phone number (Tier 1)
 *   - 250 messages/second (Tier 2, after quality rating)
 *   - Error 131030 = rate limit exceeded → back off and retry
 *
 * Webhook security:
 *   Meta signs every webhook with HMAC-SHA256 using the app secret.
 *   Header: X-Hub-Signature-256: sha256=<hex_digest>
 *   We verify this before processing ANY webhook payload.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.whatsapp.bsp-provider", havingValue = "meta")
public class MetaCloudBspClient implements WhatsAppBspClient {

    private static final String META_API_VERSION = "v19.0";
    private static final String META_BASE_URL    = "https://graph.facebook.com/" + META_API_VERSION;
    private static final String HMAC_ALGORITHM   = "HmacSHA256";

    private final WebClient webClient;
    private final AppProperties appProperties;

    public MetaCloudBspClient(
            @Qualifier("bspWebClient") WebClient bspWebClient,
            AppProperties appProperties) {

        this.appProperties = appProperties;
        // Mutate the shared WebClient to add the Meta base URL and Bearer auth header
        this.webClient = bspWebClient.mutate()
                .baseUrl(META_BASE_URL)
                .defaultHeader("Authorization", "Bearer " + appProperties.getWhatsapp().getApiKey())
                .build();

        log.info("[Meta Cloud API] Initialised — base: {}", META_BASE_URL);
    }

    // ═══════════════════════════════════════════════════════════
    // SEND TEXT MESSAGE
    // ═══════════════════════════════════════════════════════════

    @Override
    public SendMessageResponse sendTextMessage(SendTextRequest request) {
        MetaSendMessageRequest body = new MetaSendMessageRequest();
        body.setTo(normalisePhone(request.getRecipientPhone()));
        body.setType("text");

        MetaTextBody text = new MetaTextBody();
        text.setBody(request.getMessage());
        body.setText(text);

        if (request.getReplyToMessageId() != null) {
            MetaContext ctx = new MetaContext();
            ctx.setMessageId(request.getReplyToMessageId());
            body.setContext(ctx);
        }

        MetaSendResponse response = sendMessage(request.getPhoneNumberId(), body);
        return toSendMessageResponse(response, request.getPhoneNumberId());
    }

    // ═══════════════════════════════════════════════════════════
    // SEND MEDIA MESSAGE
    // ═══════════════════════════════════════════════════════════

    @Override
    public SendMessageResponse sendMediaMessage(SendMediaRequest request) {
        MetaSendMessageRequest body = new MetaSendMessageRequest();
        body.setTo(normalisePhone(request.getRecipientPhone()));

        MetaMediaBody media = new MetaMediaBody();
        media.setCaption(request.getCaption());
        media.setFilename(request.getFilename());

        // Prefer pre-uploaded media ID over URL (faster, no Meta re-download needed)
        if (request.getMediaId() != null) {
            media.setId(request.getMediaId());
        } else {
            media.setLink(request.getMediaUrl());
        }

        switch (request.getMediaType()) {
            case IMAGE    -> { body.setType("image");    body.setImage(media); }
            case VIDEO    -> { body.setType("video");    body.setVideo(media); }
            case DOCUMENT -> { body.setType("document"); body.setDocument(media); }
            case AUDIO    -> { body.setType("audio");    body.setAudio(media); }
            case STICKER  -> { body.setType("sticker");  body.setImage(media); }
        }

        MetaSendResponse response = sendMessage(request.getPhoneNumberId(), body);
        return toSendMessageResponse(response, request.getPhoneNumberId());
    }

    // ═══════════════════════════════════════════════════════════
    // SEND INTERACTIVE LIST MESSAGE
    // ═══════════════════════════════════════════════════════════

    @Override
    public SendMessageResponse sendListMessage(SendListRequest request) {
        MetaSendMessageRequest body = new MetaSendMessageRequest();
        body.setTo(normalisePhone(request.getRecipientPhone()));
        body.setType("interactive");

        MetaInteractiveBody interactive = new MetaInteractiveBody();
        interactive.setType("list");

        if (request.getHeaderText() != null) {
            MetaInteractiveHeader header = new MetaInteractiveHeader();
            header.setType("text");
            header.setText(request.getHeaderText());
            interactive.setHeader(header);
        }

        MetaInteractiveText bodyText = new MetaInteractiveText();
        bodyText.setText(request.getBodyText());
        interactive.setBody(bodyText);

        if (request.getFooterText() != null) {
            MetaInteractiveText footer = new MetaInteractiveText();
            footer.setText(request.getFooterText());
            interactive.setFooter(footer);
        }

        MetaInteractiveAction action = new MetaInteractiveAction();
        action.setButton(request.getButtonText());
        action.setSections(request.getSections().stream().map(s -> {
            MetaListSection section = new MetaListSection();
            section.setTitle(s.getTitle());
            section.setRows(s.getRows().stream().map(r -> {
                MetaListRow row = new MetaListRow();
                row.setId(r.getId());
                row.setTitle(r.getTitle());
                row.setDescription(r.getDescription());
                return row;
            }).collect(Collectors.toList()));
            return section;
        }).collect(Collectors.toList()));
        interactive.setAction(action);

        body.setInteractive(interactive);

        MetaSendResponse response = sendMessage(request.getPhoneNumberId(), body);
        return toSendMessageResponse(response, request.getPhoneNumberId());
    }

    // ═══════════════════════════════════════════════════════════
    // SEND INTERACTIVE BUTTON MESSAGE
    // ═══════════════════════════════════════════════════════════

    @Override
    public SendMessageResponse sendButtonMessage(SendButtonRequest request) {
        MetaSendMessageRequest body = new MetaSendMessageRequest();
        body.setTo(normalisePhone(request.getRecipientPhone()));
        body.setType("interactive");

        MetaInteractiveBody interactive = new MetaInteractiveBody();
        interactive.setType("button");

        MetaInteractiveText bodyText = new MetaInteractiveText();
        bodyText.setText(request.getBodyText());
        interactive.setBody(bodyText);

        if (request.getHeaderText() != null) {
            MetaInteractiveHeader header = new MetaInteractiveHeader();
            header.setType("text");
            header.setText(request.getHeaderText());
            interactive.setHeader(header);
        }

        if (request.getFooterText() != null) {
            MetaInteractiveText footer = new MetaInteractiveText();
            footer.setText(request.getFooterText());
            interactive.setFooter(footer);
        }

        MetaInteractiveAction action = new MetaInteractiveAction();
        action.setButtons(request.getButtons().stream().map(btn -> {
            MetaReplyButton replyButton = new MetaReplyButton();
            MetaReplyButton.MetaReplyButtonReply reply = new MetaReplyButton.MetaReplyButtonReply();
            reply.setId(btn.getId());
            reply.setTitle(btn.getTitle());
            replyButton.setReply(reply);
            return replyButton;
        }).collect(Collectors.toList()));
        interactive.setAction(action);

        body.setInteractive(interactive);

        MetaSendResponse response = sendMessage(request.getPhoneNumberId(), body);
        return toSendMessageResponse(response, request.getPhoneNumberId());
    }

    // ═══════════════════════════════════════════════════════════
    // SEND TEMPLATE MESSAGE
    // ═══════════════════════════════════════════════════════════

    @Override
    public SendMessageResponse sendTemplateMessage(SendTemplateRequest request) {
        MetaSendMessageRequest body = new MetaSendMessageRequest();
        body.setTo(normalisePhone(request.getRecipientPhone()));
        body.setType("template");

        MetaTemplateBody template = new MetaTemplateBody();
        template.setName(request.getTemplateName());

        MetaLanguage language = new MetaLanguage();
        language.setCode(request.getLanguageCode() != null ? request.getLanguageCode() : "en");
        template.setLanguage(language);

        if (request.getComponents() != null && !request.getComponents().isEmpty()) {
            template.setComponents(request.getComponents().stream().map(comp -> {
                MetaTemplateComponent metaComp = new MetaTemplateComponent();
                metaComp.setType(comp.getType());
                if (comp.getParameters() != null) {
                    metaComp.setParameters(comp.getParameters().stream().map(param -> {
                        MetaTemplateParameter metaParam = new MetaTemplateParameter();
                        metaParam.setType(param.getType());
                        metaParam.setText(param.getText());
                        return metaParam;
                    }).collect(Collectors.toList()));
                }
                return metaComp;
            }).collect(Collectors.toList()));
        }

        body.setTemplate(template);

        MetaSendResponse response = sendMessage(request.getPhoneNumberId(), body);
        return toSendMessageResponse(response, request.getPhoneNumberId());
    }

    // ═══════════════════════════════════════════════════════════
    // MARK MESSAGE READ
    // ═══════════════════════════════════════════════════════════

    @Override
    public void markMessageRead(String phoneNumberId, String messageId) {
        MetaMarkReadRequest body = new MetaMarkReadRequest();
        body.setMessageId(messageId);

        try {
            webClient.post()
                    .uri("/{phoneNumberId}/messages", phoneNumberId)
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block();

            log.debug("[Meta Cloud API] Marked read: messageId={}", messageId);
        } catch (Exception e) {
            // Non-critical — don't fail the main flow if read receipt fails
            log.warn("[Meta Cloud API] Failed to mark message read: messageId={}, error={}",
                    messageId, e.getMessage());
        }
    }

    // ═══════════════════════════════════════════════════════════
    // GET APPROVED TEMPLATES
    // ═══════════════════════════════════════════════════════════

    @Override
    public List<MessageTemplate> getApprovedTemplates(String phoneNumberId) {
        // Templates are fetched at the WABA (WhatsApp Business Account) level, not per number.
        // The WABA ID is extracted from the phone number's business account.
        // For simplicity: use the app's configured WABA ID from properties.
        // Full implementation would first fetch the WABA ID for this phone number.
        try {
            MetaTemplatesResponse response = webClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/{phoneNumberId}/message_templates")
                            .queryParam("fields", "name,status,category,language,components")
                            .queryParam("limit", "100")
                            .build(phoneNumberId))
                    .retrieve()
                    .bodyToMono(MetaTemplatesResponse.class)
                    .block();

            if (response == null || response.getData() == null) {
                return List.of();
            }

            return response.getData().stream()
                    .filter(t -> "APPROVED".equals(t.getStatus()))
                    .map(this::toMessageTemplate)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("[Meta Cloud API] Failed to fetch templates: {}", e.getMessage());
            return List.of();
        }
    }

    // ═══════════════════════════════════════════════════════════
    // WEBHOOK VERIFICATION
    // ═══════════════════════════════════════════════════════════

    /**
     * Validates Meta's HMAC-SHA256 webhook signature.
     *
     * Meta signs the raw request body with the app secret and sends:
     *   X-Hub-Signature-256: sha256=<hex_digest>
     *
     * We compute our own HMAC and compare in constant time to prevent
     * timing attacks.
     */
    @Override
    public boolean validateWebhookSignature(byte[] payload, String signatureHeader) {
        if (signatureHeader == null || !signatureHeader.startsWith("sha256=")) {
            log.warn("[Meta Cloud API] Missing or malformed X-Hub-Signature-256 header");
            return false;
        }

        String receivedHex = signatureHeader.substring("sha256=".length());
        String webhookSecret = appProperties.getWhatsapp().getWebhookSecret();

        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            SecretKeySpec keySpec = new SecretKeySpec(
                    webhookSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
            mac.init(keySpec);
            byte[] computedHash = mac.doFinal(payload);
            String computedHex = Hex.encodeHexString(computedHash);

            // Constant-time comparison to prevent timing attacks
            boolean valid = MessageDigestCompare.isEqual(
                    computedHex.getBytes(StandardCharsets.UTF_8),
                    receivedHex.getBytes(StandardCharsets.UTF_8));

            if (!valid) {
                log.warn("[Meta Cloud API] Webhook signature mismatch — potential spoofing attempt");
            }
            return valid;

        } catch (Exception e) {
            log.error("[Meta Cloud API] HMAC validation error: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public String verifyWebhookChallenge(String mode, String challenge, String verifyToken) {
        String expectedToken = appProperties.getWhatsapp().getWebhookVerifyToken();

        if (!"subscribe".equals(mode)) {
            throw new WebhookValidationException("hub.mode must be 'subscribe', got: " + mode);
        }
        if (!expectedToken.equals(verifyToken)) {
            throw new WebhookValidationException("hub.verify_token does not match configured token");
        }

        log.info("[Meta Cloud API] Webhook endpoint verified successfully");
        return challenge;
    }

    // ═══════════════════════════════════════════════════════════
    // PRIVATE HELPERS
    // ═══════════════════════════════════════════════════════════

    private MetaSendResponse sendMessage(String phoneNumberId, MetaSendMessageRequest body) {
        try {
            MetaSendResponse response = webClient.post()
                    .uri("/{phoneNumberId}/messages", phoneNumberId)
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(MetaSendResponse.class)
                    .block();

            if (response == null) {
                throw new BspApiException("Meta API returned empty response", 500);
            }
            log.debug("[Meta Cloud API] Message sent: waMessageId={}",
                    response.getMessages() != null && !response.getMessages().isEmpty()
                            ? response.getMessages().get(0).getId() : "unknown");
            return response;

        } catch (WebClientResponseException ex) {
            // Parse Meta error response body
            String body2 = ex.getResponseBodyAsString();
            log.error("[Meta Cloud API] HTTP {} error: {}", ex.getStatusCode().value(), body2);

            String errorCode = extractErrorCode(body2);
            String errorTitle = extractErrorMessage(body2);
            throw new BspApiException(
                    "Meta API error: " + errorTitle,
                    ex.getStatusCode().value(),
                    errorCode,
                    errorTitle);

        } catch (BspApiException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("[Meta Cloud API] Unexpected error sending message: {}", ex.getMessage(), ex);
            throw new BspApiException("Unexpected BSP error: " + ex.getMessage(), 500);
        }
    }

    private SendMessageResponse toSendMessageResponse(MetaSendResponse metaResponse,
                                                       String phoneNumberId) {
        String waMessageId = null;
        if (metaResponse.getMessages() != null && !metaResponse.getMessages().isEmpty()) {
            waMessageId = metaResponse.getMessages().get(0).getId();
        }

        return SendMessageResponse.builder()
                .bspMessageId(waMessageId)     // Meta uses the same ID internally
                .waMessageId(waMessageId)
                .status("sent")
                .build();
    }

    private MessageTemplate toMessageTemplate(MetaTemplateEntry entry) {
        MessageTemplate template = new MessageTemplate();
        template.setId(entry.getId());
        template.setName(entry.getName());
        template.setStatus(entry.getStatus());
        template.setCategory(entry.getCategory());
        template.setLanguage(entry.getLanguage());
        return template;
    }

    /**
     * Normalise phone number to E.164 without '+' prefix.
     * Meta requires numbers WITHOUT the leading '+'.
     * Example: +2348012345678 → 2348012345678
     */
    private String normalisePhone(String phone) {
        if (phone == null) return null;
        return phone.startsWith("+") ? phone.substring(1) : phone;
    }

    private String extractErrorCode(String responseBody) {
        try {
            if (responseBody.contains("\"code\"")) {
                int start = responseBody.indexOf("\"code\"") + 7;
                int end = responseBody.indexOf(",", start);
                if (end == -1) end = responseBody.indexOf("}", start);
                return responseBody.substring(start, end).trim().replace("\"", "");
            }
        } catch (Exception ignored) {}
        return "UNKNOWN";
    }

    private String extractErrorMessage(String responseBody) {
        try {
            if (responseBody.contains("\"message\"")) {
                int start = responseBody.indexOf("\"message\"") + 11;
                char startChar = responseBody.charAt(start);
                if (startChar == '"') {
                    start++;
                    int end = responseBody.indexOf("\"", start);
                    return responseBody.substring(start, end);
                }
            }
        } catch (Exception ignored) {}
        return responseBody.length() > 200 ? responseBody.substring(0, 200) : responseBody;
    }

    /**
     * Constant-time byte array comparison (prevents timing attacks on HMAC).
     */
    private static class MessageDigestCompare {
        static boolean isEqual(byte[] a, byte[] b) {
            if (a.length != b.length) return false;
            int result = 0;
            for (int i = 0; i < a.length; i++) {
                result |= a[i] ^ b[i];
            }
            return result == 0;
        }
    }
}
