package com.whatsappbusinessos.modules.whatsapp.client.meta;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Map;

/**
 * Raw JSON response models for the Meta WhatsApp Cloud API.
 *
 * These are internal to the MetaCloudBspClient — never exposed
 * to the rest of the application. The client translates these
 * into the platform's WhatsAppDtos.SendMessageResponse.
 *
 * API version: v19.0
 * Docs: https://developers.facebook.com/docs/whatsapp/cloud-api/reference/messages
 */
public final class MetaApiModels {

    private MetaApiModels() {}

    // ── Outbound: request body sent to Meta ───────────────────

    @Getter
    @Setter
    public static class MetaSendMessageRequest {

        @JsonProperty("messaging_product")
        private String messagingProduct = "whatsapp";

        @JsonProperty("recipient_type")
        private String recipientType = "individual";

        private String to;                   // E.164 recipient phone number
        private String type;                 // "text" | "image" | "video" | "document" | "audio" | "template" | "interactive"
        private MetaTextBody text;
        private MetaMediaBody image;
        private MetaMediaBody video;
        private MetaMediaBody document;
        private MetaMediaBody audio;
        private MetaTemplateBody template;
        private MetaInteractiveBody interactive;
        private MetaContext context;         // For replying to a specific message
    }

    @Getter
    @Setter
    public static class MetaTextBody {
        private String body;

        @JsonProperty("preview_url")
        private boolean previewUrl = false;
    }

    @Getter
    @Setter
    public static class MetaMediaBody {
        private String id;                   // Media ID (uploaded via /media endpoint)
        private String link;                 // Public URL (alternative to id)
        private String caption;
        private String filename;             // For documents only
    }

    @Getter
    @Setter
    public static class MetaTemplateBody {
        private String name;
        private MetaLanguage language;
        private List<MetaTemplateComponent> components;
    }

    @Getter
    @Setter
    public static class MetaLanguage {
        private String code;                 // e.g. "en_US", "en"
    }

    @Getter
    @Setter
    public static class MetaTemplateComponent {
        private String type;                 // "header" | "body" | "button"
        private String sub_type;             // For buttons: "quick_reply" | "url"
        private Integer index;               // Button index
        private List<MetaTemplateParameter> parameters;
    }

    @Getter
    @Setter
    public static class MetaTemplateParameter {
        private String type;                 // "text" | "image" | "document" | "video"
        private String text;
        private MetaMediaBody image;
        private MetaMediaBody document;
        private MetaMediaBody video;
    }

    @Getter
    @Setter
    public static class MetaInteractiveBody {
        private String type;                 // "list" | "button"
        private MetaInteractiveHeader header;
        private MetaInteractiveText body;
        private MetaInteractiveText footer;
        private MetaInteractiveAction action;
    }

    @Getter
    @Setter
    public static class MetaInteractiveHeader {
        private String type;                 // "text" | "image" | "video" | "document"
        private String text;
        private MetaMediaBody image;
    }

    @Getter
    @Setter
    public static class MetaInteractiveText {
        private String text;
    }

    @Getter
    @Setter
    public static class MetaInteractiveAction {
        private String button;               // For list: button label
        private List<MetaListSection> sections;
        private List<MetaReplyButton> buttons;
    }

    @Getter
    @Setter
    public static class MetaListSection {
        private String title;
        private List<MetaListRow> rows;
    }

    @Getter
    @Setter
    public static class MetaListRow {
        private String id;
        private String title;
        private String description;
    }

    @Getter
    @Setter
    public static class MetaReplyButton {
        private String type = "reply";
        private MetaReplyButtonReply reply;

        @Getter @Setter
        public static class MetaReplyButtonReply {
            private String id;
            private String title;
        }
    }

    @Getter
    @Setter
    public static class MetaContext {
        @JsonProperty("message_id")
        private String messageId;
    }

    // ── Inbound: success response from Meta ───────────────────

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MetaSendResponse {

        @JsonProperty("messaging_product")
        private String messagingProduct;

        private List<MetaContact> contacts;
        private List<MetaMessage> messages;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MetaContact {

        @JsonProperty("input")
        private String input;                // Original input phone number

        @JsonProperty("wa_id")
        private String waId;                 // WhatsApp normalised number
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MetaMessage {
        private String id;                   // wamid.xxx — WhatsApp's own message ID
    }

    // ── Inbound: error response from Meta ─────────────────────

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MetaErrorResponse {
        private MetaError error;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MetaError {
        private int code;
        private String message;
        private String type;

        @JsonProperty("error_subcode")
        private Integer errorSubcode;

        @JsonProperty("fbtrace_id")
        private String fbtraceId;

        @JsonProperty("error_data")
        private MetaErrorData errorData;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MetaErrorData {
        private String details;

        @JsonProperty("messaging_product")
        private String messagingProduct;
    }

    // ── Templates list response ───────────────────────────────

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MetaTemplatesResponse {
        private List<MetaTemplateEntry> data;
        private MetaPaging paging;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MetaTemplateEntry {
        private String id;
        private String name;
        private String status;               // "APPROVED" | "PENDING" | "REJECTED" | "PAUSED"
        private String category;             // "MARKETING" | "UTILITY" | "AUTHENTICATION"
        private String language;
        private List<Map<String, Object>> components;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MetaPaging {
        private MetaCursors cursors;
        private String next;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MetaCursors {
        private String before;
        private String after;
    }

    // ── Mark read request ─────────────────────────────────────

    @Getter
    @Setter
    public static class MetaMarkReadRequest {

        @JsonProperty("messaging_product")
        private String messagingProduct = "whatsapp";

        private String status = "read";

        @JsonProperty("message_id")
        private String messageId;
    }
}
