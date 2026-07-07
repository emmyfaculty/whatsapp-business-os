package com.whatsappbusinessos.modules.whatsapp.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Map;

/**
 * WhatsApp module DTOs.
 *
 * Grouped into:
 * - Outbound message request types (SendTextRequest, SendMediaRequest, etc.)
 * - API response types (SendMessageResponse, MessageTemplate)
 * - Inbound webhook payload types (WebhookPayload, IncomingMessage)
 */
public final class WhatsAppDtos {

    private WhatsAppDtos() {}

    // ═══════════════════════════════════════════════════════════
    // OUTBOUND MESSAGE REQUESTS
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Builder
    @Schema(description = "Send a plain text WhatsApp message")
    public static class SendTextRequest {
        private final String phoneNumberId;      // Sender's WhatsApp phone number ID
        private final String recipientPhone;     // Recipient in E.164 format: +2348012345678
        private final String message;
        private final String replyToMessageId;   // Optional: thread the reply
    }

    @Getter
    @Builder
    @Schema(description = "Send a media message (image, video, document, audio)")
    public static class SendMediaRequest {
        private final String phoneNumberId;
        private final String recipientPhone;
        private final MediaType mediaType;
        private final String mediaUrl;
        private final String mediaId;            // BSP-stored media ID (alternative to URL)
        private final String caption;
        private final String filename;           // For documents

        public enum MediaType { IMAGE, VIDEO, DOCUMENT, AUDIO, STICKER }
    }

    @Getter
    @Builder
    public static class SendListRequest {
        private final String phoneNumberId;
        private final String recipientPhone;
        private final String headerText;
        private final String bodyText;
        private final String footerText;
        private final String buttonText;         // The text on the list trigger button
        private final List<ListSection> sections;

        @Getter @Builder
        public static class ListSection {
            private final String title;
            private final List<ListRow> rows;
        }

        @Getter @Builder
        public static class ListRow {
            private final String id;
            private final String title;
            private final String description;
        }
    }

    @Getter
    @Builder
    public static class SendButtonRequest {
        private final String phoneNumberId;
        private final String recipientPhone;
        private final String headerText;
        private final String bodyText;
        private final String footerText;
        private final List<ReplyButton> buttons;

        @Getter @Builder
        public static class ReplyButton {
            private final String id;
            private final String title;
        }
    }

    @Getter
    @Builder
    @Schema(description = "Send a WhatsApp-approved template message")
    public static class SendTemplateRequest {
        private final String phoneNumberId;
        private final String recipientPhone;
        private final String templateName;
        private final String languageCode;       // e.g. "en_US", "en"
        private final List<TemplateComponent> components;

        @Getter @Builder
        public static class TemplateComponent {
            private final String type;           // "header", "body", "button"
            private final List<TemplateParameter> parameters;
        }

        @Getter @Builder
        public static class TemplateParameter {
            private final String type;           // "text", "image", "document"
            private final String text;
            private final String imageUrl;
            private final String documentUrl;
        }
    }

    // ═══════════════════════════════════════════════════════════
    // BSP RESPONSES
    // ═══════════════════════════════════════════════════════════

    @Getter
    @Builder
    @Schema(description = "Result of a message send operation")
    public static class SendMessageResponse {
        private final String bspMessageId;       // Provider's message ID
        private final String waMessageId;        // WhatsApp's own message ID
        private final String status;             // "sent", "queued", "failed"
        private final String errorCode;
        private final String errorMessage;

        public boolean isSuccessful() {
            return "sent".equals(status) || "queued".equals(status);
        }
    }

    @Getter
    @Setter
    @Schema(description = "WhatsApp-approved message template")
    public static class MessageTemplate {
        private String id;
        private String name;
        private String status;                   // "APPROVED", "PENDING", "REJECTED"
        private String category;
        private String language;
        private List<TemplateComponent> components;

        @Getter @Setter
        public static class TemplateComponent {
            private String type;
            private String format;
            private String text;
            private List<Map<String, String>> buttons;
        }
    }

    // ═══════════════════════════════════════════════════════════
    // INBOUND WEBHOOK PAYLOAD (Meta format — BSP-agnostic)
    // ═══════════════════════════════════════════════════════════

    /**
     * Top-level Meta webhook payload.
     * Normalised to this format by each BSP adapter.
     */
    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WebhookPayload {
        private String object;
        private List<WebhookEntry> entry;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WebhookEntry {
        private String id;
        private List<WebhookChange> changes;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WebhookChange {
        private WebhookValue value;
        private String field;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WebhookValue {
        @JsonProperty("messaging_product")
        private String messagingProduct;

        private WebhookMetadata metadata;

        private List<WebhookContact> contacts;

        private List<IncomingMessage> messages;

        private List<MessageStatus> statuses;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WebhookMetadata {
        @JsonProperty("display_phone_number")
        private String displayPhoneNumber;

        @JsonProperty("phone_number_id")
        private String phoneNumberId;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WebhookContact {
        private WebhookContactProfile profile;
        @JsonProperty("wa_id")
        private String waId;

        @Getter @Setter
        public static class WebhookContactProfile {
            private String name;
        }
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class IncomingMessage {
        private String id;
        private String from;                     // Sender's phone number
        private String timestamp;
        private String type;                     // "text", "image", "document", "audio", "video", "interactive"
        private TextContent text;
        private MediaContent image;
        private MediaContent video;
        private MediaContent document;
        private MediaContent audio;
        private InteractiveContent interactive;
        private MessageContext context;          // If replying to a message

        @Getter @Setter
        public static class TextContent {
            private String body;
        }

        @Getter @Setter
        public static class MediaContent {
            private String id;
            private String mimeType;
            private String sha256;
            private String caption;
            private String filename;
        }

        @Getter @Setter
        public static class InteractiveContent {
            private String type;
            private ButtonReply buttonReply;
            private ListReply listReply;

            @Getter @Setter
            public static class ButtonReply {
                private String id;
                private String title;
            }

            @Getter @Setter
            public static class ListReply {
                private String id;
                private String title;
                private String description;
            }
        }

        @Getter @Setter
        public static class MessageContext {
            private String from;
            private String id;
        }
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MessageStatus {
        private String id;
        private String status;                   // "sent", "delivered", "read", "failed"
        private String timestamp;
        @JsonProperty("recipient_id")
        private String recipientId;
        private MessageError errors;

        @Getter @Setter
        public static class MessageError {
            private int code;
            private String title;
        }
    }
}
