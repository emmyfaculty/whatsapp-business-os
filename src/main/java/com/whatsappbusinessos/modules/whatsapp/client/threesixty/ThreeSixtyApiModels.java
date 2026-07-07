package com.whatsappbusinessos.modules.whatsapp.client.threesixty;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Map;

/**
 * 360Dialog API response and request models.
 *
 * 360Dialog acts as a BSP (Business Solution Provider) on top of Meta's API.
 * Their API closely mirrors the Meta Cloud API format but differs in:
 *
 * 1. Authentication: D360-API-KEY header (not Bearer token)
 * 2. Base URL:       https://waba.360dialog.io/v1  (not graph.facebook.com)
 * 3. Phone ID:       Uses the registered partner channel ID
 * 4. Webhooks:       Same Meta payload format, but signed with their own secret
 * 5. Media:          Upload via their /media endpoint first
 * 6. Templates:      Fetched via their /configs/templates endpoint
 *
 * Docs: https://docs.360dialog.com/whatsapp-api/whatsapp-api/messaging
 */
public final class ThreeSixtyApiModels {

    private ThreeSixtyApiModels() {}

    // ── Outbound: send message body ───────────────────────────

    @Getter
    @Setter
    public static class ThreeSixtySendRequest {

        @JsonProperty("messaging_product")
        private String messagingProduct = "whatsapp";

        @JsonProperty("recipient_type")
        private String recipientType = "individual";

        private String to;
        private String type;

        private ThreeSixtyTextBody text;
        private ThreeSixtyMediaBody image;
        private ThreeSixtyMediaBody video;
        private ThreeSixtyMediaBody document;
        private ThreeSixtyMediaBody audio;
        private ThreeSixtyTemplateBody template;
        private ThreeSixtyInteractiveBody interactive;
        private ThreeSixtyContext context;
    }

    @Getter @Setter
    public static class ThreeSixtyTextBody {
        private String body;

        @JsonProperty("preview_url")
        private boolean previewUrl = false;
    }

    @Getter @Setter
    public static class ThreeSixtyMediaBody {
        private String id;
        private String link;
        private String caption;
        private String filename;
    }

    @Getter @Setter
    public static class ThreeSixtyTemplateBody {
        private String name;
        private ThreeSixtyLanguage language;
        private List<ThreeSixtyTemplateComponent> components;
    }

    @Getter @Setter
    public static class ThreeSixtyLanguage {
        private String code;
    }

    @Getter @Setter
    public static class ThreeSixtyTemplateComponent {
        private String type;
        private List<ThreeSixtyTemplateParam> parameters;
    }

    @Getter @Setter
    public static class ThreeSixtyTemplateParam {
        private String type;
        private String text;
    }

    @Getter @Setter
    public static class ThreeSixtyInteractiveBody {
        private String type;
        private ThreeSixtyInteractiveSection header;
        private ThreeSixtyInteractiveSection body;
        private ThreeSixtyInteractiveSection footer;
        private ThreeSixtyInteractiveAction action;
    }

    @Getter @Setter
    public static class ThreeSixtyInteractiveSection {
        private String type;
        private String text;
    }

    @Getter @Setter
    public static class ThreeSixtyInteractiveAction {
        private String button;
        private List<ThreeSixtyListSection> sections;
        private List<ThreeSixtyReplyButton> buttons;
    }

    @Getter @Setter
    public static class ThreeSixtyListSection {
        private String title;
        private List<ThreeSixtyListRow> rows;
    }

    @Getter @Setter
    public static class ThreeSixtyListRow {
        private String id;
        private String title;
        private String description;
    }

    @Getter @Setter
    public static class ThreeSixtyReplyButton {
        private String type = "reply";
        private ThreeSixtyButtonReply reply;

        @Getter @Setter
        public static class ThreeSixtyButtonReply {
            private String id;
            private String title;
        }
    }

    @Getter @Setter
    public static class ThreeSixtyContext {
        @JsonProperty("message_id")
        private String messageId;
    }

    // ── Inbound: send response ────────────────────────────────

    @Getter @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ThreeSixtySendResponse {

        @JsonProperty("messaging_product")
        private String messagingProduct;

        private List<ThreeSixtyContact> contacts;
        private List<ThreeSixtyMessage> messages;
    }

    @Getter @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ThreeSixtyContact {
        private String input;

        @JsonProperty("wa_id")
        private String waId;
    }

    @Getter @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ThreeSixtyMessage {
        private String id;             // wamid.xxx
    }

    // ── Error response ────────────────────────────────────────

    @Getter @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ThreeSixtyErrorResponse {
        private List<ThreeSixtyError> errors;
        private ThreeSixtyMeta meta;
    }

    @Getter @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ThreeSixtyError {
        private int code;
        private String title;
        private String details;
        private String href;
    }

    @Getter @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ThreeSixtyMeta {
        @JsonProperty("api_status")
        private String apiStatus;

        private String version;
    }

    // ── Mark read ─────────────────────────────────────────────

    @Getter @Setter
    public static class ThreeSixtyMarkReadRequest {

        @JsonProperty("messaging_product")
        private String messagingProduct = "whatsapp";

        private String status = "read";

        @JsonProperty("message_id")
        private String messageId;
    }

    // ── Templates response ────────────────────────────────────

    @Getter @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ThreeSixtyTemplatesResponse {
        private List<ThreeSixtyTemplateEntry> waba_templates;
        private List<ThreeSixtyTemplateEntry> templates;  // fallback field name
    }

    @Getter @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ThreeSixtyTemplateEntry {
        private String id;
        private String name;
        private String status;
        private String category;
        private String language;
        private List<Map<String, Object>> components;
    }
}
