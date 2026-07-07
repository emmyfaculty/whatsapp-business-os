package com.whatsappbusinessos.modules.whatsapp.client.threesixty;

import com.whatsappbusinessos.config.AppProperties;
import com.whatsappbusinessos.modules.whatsapp.client.BspApiException;
import com.whatsappbusinessos.modules.whatsapp.client.WhatsAppBspClient;
import com.whatsappbusinessos.modules.whatsapp.client.threesixty.ThreeSixtyApiModels.*;
import com.whatsappbusinessos.modules.whatsapp.dto.WhatsAppDtos.*;
import com.whatsappbusinessos.common.exception.WbosExceptions.WebhookValidationException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.codec.binary.Hex;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 360Dialog BSP client implementation.
 *
 * Activated when: app.whatsapp.bsp-provider=threesixty
 *
 * Key differences from Meta Cloud API direct:
 *   - Auth header:  D360-API-KEY  (not Authorization: Bearer)
 *   - Base URL:     https://waba.360dialog.io/v1
 *   - Messages URL: POST /messages  (no phone number ID in path)
 *   - Templates:    GET /configs/templates
 *   - Media upload: POST /media
 *
 * 360Dialog charges per conversation (not per message) and provides:
 *   - Nigerian WhatsApp Business API access
 *   - Dedicated sandbox numbers for testing
 *   - Dashboard at https://hub.360dialog.com
 *
 * Setup:
 *   1. Create account at https://www.360dialog.com/
 *   2. Submit business verification
 *   3. Get your D360-API-KEY from the Hub dashboard
 *   4. Set app.whatsapp.bsp-provider=threesixty
 *   5. Set app.whatsapp.api-key=<your-D360-API-KEY>
 *   6. Set app.whatsapp.api-base-url=https://waba.360dialog.io/v1
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.whatsapp.bsp-provider", havingValue = "threesixty")
public class ThreeSixtyBspClient implements WhatsAppBspClient {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String AUTH_HEADER    = "D360-API-KEY";

    private final WebClient webClient;
    private final AppProperties appProperties;

    public ThreeSixtyBspClient(
            @Qualifier("bspWebClient") WebClient bspWebClient,
            AppProperties appProperties) {

        this.appProperties = appProperties;
        String baseUrl = appProperties.getWhatsapp().getApiBaseUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = "https://waba.360dialog.io/v1";
        }

        this.webClient = bspWebClient.mutate()
                .baseUrl(baseUrl)
                .defaultHeader(AUTH_HEADER, appProperties.getWhatsapp().getApiKey())
                .build();

        log.info("[360Dialog] Initialised — base: {}", baseUrl);
    }

    // ═══════════════════════════════════════════════════════════
    // SEND TEXT MESSAGE
    // ═══════════════════════════════════════════════════════════

    @Override
    public SendMessageResponse sendTextMessage(SendTextRequest request) {
        ThreeSixtySendRequest body = new ThreeSixtySendRequest();
        body.setTo(normalisePhone(request.getRecipientPhone()));
        body.setType("text");

        ThreeSixtyTextBody text = new ThreeSixtyTextBody();
        text.setBody(request.getMessage());
        body.setText(text);

        if (request.getReplyToMessageId() != null) {
            ThreeSixtyContext ctx = new ThreeSixtyContext();
            ctx.setMessageId(request.getReplyToMessageId());
            body.setContext(ctx);
        }

        // 360Dialog: phone number ID is not in the URL path — it's channel-scoped via the API key
        ThreeSixtySendResponse response = send(body);
        return toResponse(response);
    }

    // ═══════════════════════════════════════════════════════════
    // SEND MEDIA MESSAGE
    // ═══════════════════════════════════════════════════════════

    @Override
    public SendMessageResponse sendMediaMessage(SendMediaRequest request) {
        ThreeSixtySendRequest body = new ThreeSixtySendRequest();
        body.setTo(normalisePhone(request.getRecipientPhone()));

        ThreeSixtyMediaBody media = new ThreeSixtyMediaBody();
        media.setCaption(request.getCaption());
        media.setFilename(request.getFilename());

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

        return toResponse(send(body));
    }

    // ═══════════════════════════════════════════════════════════
    // SEND INTERACTIVE LIST MESSAGE
    // ═══════════════════════════════════════════════════════════

    @Override
    public SendMessageResponse sendListMessage(SendListRequest request) {
        ThreeSixtySendRequest body = new ThreeSixtySendRequest();
        body.setTo(normalisePhone(request.getRecipientPhone()));
        body.setType("interactive");

        ThreeSixtyInteractiveBody interactive = new ThreeSixtyInteractiveBody();
        interactive.setType("list");

        if (request.getHeaderText() != null) {
            ThreeSixtyInteractiveSection header = new ThreeSixtyInteractiveSection();
            header.setType("text");
            header.setText(request.getHeaderText());
            interactive.setHeader(header);
        }

        ThreeSixtyInteractiveSection bodySection = new ThreeSixtyInteractiveSection();
        bodySection.setType("text");
        bodySection.setText(request.getBodyText());
        interactive.setBody(bodySection);

        if (request.getFooterText() != null) {
            ThreeSixtyInteractiveSection footer = new ThreeSixtyInteractiveSection();
            footer.setType("text");
            footer.setText(request.getFooterText());
            interactive.setFooter(footer);
        }

        ThreeSixtyInteractiveAction action = new ThreeSixtyInteractiveAction();
        action.setButton(request.getButtonText());
        action.setSections(request.getSections().stream().map(s -> {
            ThreeSixtyListSection section = new ThreeSixtyListSection();
            section.setTitle(s.getTitle());
            section.setRows(s.getRows().stream().map(r -> {
                ThreeSixtyListRow row = new ThreeSixtyListRow();
                row.setId(r.getId());
                row.setTitle(r.getTitle());
                row.setDescription(r.getDescription());
                return row;
            }).collect(Collectors.toList()));
            return section;
        }).collect(Collectors.toList()));
        interactive.setAction(action);
        body.setInteractive(interactive);

        return toResponse(send(body));
    }

    // ═══════════════════════════════════════════════════════════
    // SEND BUTTON MESSAGE
    // ═══════════════════════════════════════════════════════════

    @Override
    public SendMessageResponse sendButtonMessage(SendButtonRequest request) {
        ThreeSixtySendRequest body = new ThreeSixtySendRequest();
        body.setTo(normalisePhone(request.getRecipientPhone()));
        body.setType("interactive");

        ThreeSixtyInteractiveBody interactive = new ThreeSixtyInteractiveBody();
        interactive.setType("button");

        ThreeSixtyInteractiveSection bodySection = new ThreeSixtyInteractiveSection();
        bodySection.setType("text");
        bodySection.setText(request.getBodyText());
        interactive.setBody(bodySection);

        if (request.getHeaderText() != null) {
            ThreeSixtyInteractiveSection header = new ThreeSixtyInteractiveSection();
            header.setType("text");
            header.setText(request.getHeaderText());
            interactive.setHeader(header);
        }

        ThreeSixtyInteractiveAction action = new ThreeSixtyInteractiveAction();
        action.setButtons(request.getButtons().stream().map(btn -> {
            ThreeSixtyReplyButton replyBtn = new ThreeSixtyReplyButton();
            ThreeSixtyReplyButton.ThreeSixtyButtonReply reply =
                    new ThreeSixtyReplyButton.ThreeSixtyButtonReply();
            reply.setId(btn.getId());
            reply.setTitle(btn.getTitle());
            replyBtn.setReply(reply);
            return replyBtn;
        }).collect(Collectors.toList()));
        interactive.setAction(action);
        body.setInteractive(interactive);

        return toResponse(send(body));
    }

    // ═══════════════════════════════════════════════════════════
    // SEND TEMPLATE MESSAGE
    // ═══════════════════════════════════════════════════════════

    @Override
    public SendMessageResponse sendTemplateMessage(SendTemplateRequest request) {
        ThreeSixtySendRequest body = new ThreeSixtySendRequest();
        body.setTo(normalisePhone(request.getRecipientPhone()));
        body.setType("template");

        ThreeSixtyTemplateBody template = new ThreeSixtyTemplateBody();
        template.setName(request.getTemplateName());

        ThreeSixtyLanguage language = new ThreeSixtyLanguage();
        language.setCode(request.getLanguageCode() != null ? request.getLanguageCode() : "en");
        template.setLanguage(language);

        if (request.getComponents() != null && !request.getComponents().isEmpty()) {
            template.setComponents(request.getComponents().stream().map(comp -> {
                ThreeSixtyTemplateComponent metaComp = new ThreeSixtyTemplateComponent();
                metaComp.setType(comp.getType());
                if (comp.getParameters() != null) {
                    metaComp.setParameters(comp.getParameters().stream().map(p -> {
                        ThreeSixtyTemplateParam param = new ThreeSixtyTemplateParam();
                        param.setType(p.getType());
                        param.setText(p.getText());
                        return param;
                    }).collect(Collectors.toList()));
                }
                return metaComp;
            }).collect(Collectors.toList()));
        }

        body.setTemplate(template);
        return toResponse(send(body));
    }

    // ═══════════════════════════════════════════════════════════
    // MARK MESSAGE READ
    // ═══════════════════════════════════════════════════════════

    @Override
    public void markMessageRead(String phoneNumberId, String messageId) {
        ThreeSixtyMarkReadRequest body = new ThreeSixtyMarkReadRequest();
        body.setMessageId(messageId);

        try {
            webClient.post()
                    .uri("/messages")
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block();
            log.debug("[360Dialog] Marked read: messageId={}", messageId);
        } catch (Exception e) {
            log.warn("[360Dialog] Failed to mark message read: {}", e.getMessage());
        }
    }

    // ═══════════════════════════════════════════════════════════
    // GET APPROVED TEMPLATES
    // ═══════════════════════════════════════════════════════════

    @Override
    public List<MessageTemplate> getApprovedTemplates(String phoneNumberId) {
        try {
            ThreeSixtyTemplatesResponse response = webClient.get()
                    .uri("/configs/templates")
                    .retrieve()
                    .bodyToMono(ThreeSixtyTemplatesResponse.class)
                    .block();

            if (response == null) return List.of();

            // Handle both possible field names in 360Dialog's response
            List<ThreeSixtyTemplateEntry> entries = response.getWaba_templates() != null
                    ? response.getWaba_templates()
                    : (response.getTemplates() != null ? response.getTemplates() : List.of());

            return entries.stream()
                    .filter(t -> "APPROVED".equalsIgnoreCase(t.getStatus()))
                    .map(entry -> {
                        MessageTemplate template = new MessageTemplate();
                        template.setId(entry.getId());
                        template.setName(entry.getName());
                        template.setStatus(entry.getStatus());
                        template.setCategory(entry.getCategory());
                        template.setLanguage(entry.getLanguage());
                        return template;
                    })
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("[360Dialog] Failed to fetch templates: {}", e.getMessage());
            return List.of();
        }
    }

    // ═══════════════════════════════════════════════════════════
    // WEBHOOK VERIFICATION
    // ═══════════════════════════════════════════════════════════

    /**
     * 360Dialog uses the same HMAC-SHA256 webhook signing as Meta.
     * Header: D360-Signature: sha256=<hex_digest>
     * (they also send X-Hub-Signature-256 for compatibility)
     */
    @Override
    public boolean validateWebhookSignature(byte[] payload, String signatureHeader) {
        if (signatureHeader == null) {
            log.warn("[360Dialog] Missing webhook signature header");
            return false;
        }

        String hexSignature = signatureHeader.startsWith("sha256=")
                ? signatureHeader.substring(7)
                : signatureHeader;

        String secret = appProperties.getWhatsapp().getWebhookSecret();

        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            String computed = Hex.encodeHexString(mac.doFinal(payload));

            boolean valid = constantTimeEquals(computed, hexSignature);
            if (!valid) {
                log.warn("[360Dialog] Webhook signature mismatch");
            }
            return valid;

        } catch (Exception e) {
            log.error("[360Dialog] HMAC validation error: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public String verifyWebhookChallenge(String mode, String challenge, String verifyToken) {
        if (!"subscribe".equals(mode)) {
            throw new WebhookValidationException("hub.mode must be 'subscribe'");
        }
        if (!appProperties.getWhatsapp().getWebhookVerifyToken().equals(verifyToken)) {
            throw new WebhookValidationException("hub.verify_token mismatch");
        }
        log.info("[360Dialog] Webhook endpoint verified");
        return challenge;
    }

    // ═══════════════════════════════════════════════════════════
    // PRIVATE HELPERS
    // ═══════════════════════════════════════════════════════════

    private ThreeSixtySendResponse send(ThreeSixtySendRequest body) {
        try {
            ThreeSixtySendResponse response = webClient.post()
                    .uri("/messages")
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(ThreeSixtySendResponse.class)
                    .block();

            if (response == null) {
                throw new BspApiException("360Dialog returned empty response", 500);
            }
            return response;

        } catch (WebClientResponseException ex) {
            String responseBody = ex.getResponseBodyAsString();
            log.error("[360Dialog] HTTP {} error: {}", ex.getStatusCode().value(), responseBody);
            throw new BspApiException(
                    "360Dialog API error: " + responseBody,
                    ex.getStatusCode().value());
        } catch (BspApiException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("[360Dialog] Unexpected error: {}", ex.getMessage(), ex);
            throw new BspApiException("Unexpected 360Dialog error: " + ex.getMessage(), 500);
        }
    }

    private SendMessageResponse toResponse(ThreeSixtySendResponse response) {
        String waMessageId = null;
        if (response.getMessages() != null && !response.getMessages().isEmpty()) {
            waMessageId = response.getMessages().get(0).getId();
        }
        return SendMessageResponse.builder()
                .bspMessageId(waMessageId)
                .waMessageId(waMessageId)
                .status("sent")
                .build();
    }

    /** 360Dialog sends numbers WITHOUT '+' in their payload, just like Meta */
    private String normalisePhone(String phone) {
        if (phone == null) return null;
        return phone.startsWith("+") ? phone.substring(1) : phone;
    }

    private boolean constantTimeEquals(String a, String b) {
        if (a.length() != b.length()) return false;
        int result = 0;
        for (int i = 0; i < a.length(); i++) {
            result |= a.charAt(i) ^ b.charAt(i);
        }
        return result == 0;
    }
}
