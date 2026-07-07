package com.whatsappbusinessos.modules.whatsapp;

import com.whatsappbusinessos.config.AppProperties;
import com.whatsappbusinessos.modules.whatsapp.client.WhatsAppBspClient;
import com.whatsappbusinessos.modules.whatsapp.client.MockBspClient;
import com.whatsappbusinessos.modules.whatsapp.dto.WhatsAppDtos.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;

/**
 * BSP Contract Tests — verify that all WhatsAppBspClient implementations
 * honour the interface contract correctly.
 *
 * These tests run against the MockBspClient (always available).
 * For real BSP providers, the same contract tests run against WireMock
 * stubs in MetaCloudBspClientTest and ThreeSixtyBspClientTest.
 *
 * Contract rules:
 *   1. sendTextMessage()   must return a non-null response with a status
 *   2. isSuccessful()      must be true for "sent" and "queued" statuses
 *   3. markMessageRead()   must not throw on any input
 *   4. getApprovedTemplates() must return a non-null list
 *   5. verifyWebhookChallenge() must return the challenge string on success
 *   6. validateWebhookSignature() must return boolean (not throw)
 */
@DisplayName("WhatsAppBspClient Contract Tests")
class BspClientContractTest {

    private final WhatsAppBspClient mockClient = buildMockClient();

    static Stream<WhatsAppBspClient> allClients() {
        return Stream.of(buildMockClient());
        // In a real CI environment, add WireMock-backed Meta and 360Dialog clients here
    }

    // ── sendTextMessage contract ──────────────────────────────

    @Test
    @DisplayName("sendTextMessage: must return non-null response")
    void sendTextMessageReturnsNonNull() {
        SendMessageResponse response = mockClient.sendTextMessage(
                SendTextRequest.builder()
                        .phoneNumberId("phone-id-001")
                        .recipientPhone("+2348012345678")
                        .message("Contract test message")
                        .build());

        assertThat(response).isNotNull();
        assertThat(response.getStatus()).isNotNull().isNotBlank();
    }

    @Test
    @DisplayName("sendTextMessage: successful send must have isSuccessful() = true")
    void sendTextMessageSuccessfulIsTrue() {
        SendMessageResponse response = mockClient.sendTextMessage(
                SendTextRequest.builder()
                        .phoneNumberId("phone-id-001")
                        .recipientPhone("+2348012345678")
                        .message("Test")
                        .build());

        assertThat(response.isSuccessful()).isTrue();
    }

    // ── sendMediaMessage contract ─────────────────────────────

    @Test
    @DisplayName("sendMediaMessage: must handle IMAGE type without throwing")
    void sendMediaMessageImageContract() {
        assertThatNoException().isThrownBy(() -> mockClient.sendMediaMessage(
                SendMediaRequest.builder()
                        .phoneNumberId("phone-id-001")
                        .recipientPhone("+2348012345678")
                        .mediaType(SendMediaRequest.MediaType.IMAGE)
                        .mediaUrl("https://example.com/image.jpg")
                        .caption("Test image")
                        .build()));
    }

    @Test
    @DisplayName("sendMediaMessage: must handle DOCUMENT type without throwing")
    void sendMediaMessageDocumentContract() {
        assertThatNoException().isThrownBy(() -> mockClient.sendMediaMessage(
                SendMediaRequest.builder()
                        .phoneNumberId("phone-id-001")
                        .recipientPhone("+2348012345678")
                        .mediaType(SendMediaRequest.MediaType.DOCUMENT)
                        .mediaUrl("https://example.com/invoice.pdf")
                        .filename("invoice.pdf")
                        .build()));
    }

    // ── sendTemplateMessage contract ──────────────────────────

    @Test
    @DisplayName("sendTemplateMessage: must return successful response")
    void sendTemplateMessageContract() {
        SendMessageResponse response = mockClient.sendTemplateMessage(
                SendTemplateRequest.builder()
                        .phoneNumberId("phone-id-001")
                        .recipientPhone("+2348012345678")
                        .templateName("hello_world")
                        .languageCode("en_US")
                        .build());

        assertThat(response).isNotNull();
        assertThat(response.isSuccessful()).isTrue();
    }

    @Test
    @DisplayName("sendTemplateMessage: must accept null components (minimal template)")
    void sendTemplateWithNullComponentsContract() {
        assertThatNoException().isThrownBy(() -> mockClient.sendTemplateMessage(
                SendTemplateRequest.builder()
                        .phoneNumberId("phone-id-001")
                        .recipientPhone("+2348012345678")
                        .templateName("minimal_template")
                        .languageCode("en")
                        .components(null)
                        .build()));
    }

    // ── sendListMessage contract ──────────────────────────────

    @Test
    @DisplayName("sendListMessage: must return successful response")
    void sendListMessageContract() {
        SendMessageResponse response = mockClient.sendListMessage(
                SendListRequest.builder()
                        .phoneNumberId("phone-id-001")
                        .recipientPhone("+2348012345678")
                        .bodyText("Select an option")
                        .buttonText("Options")
                        .sections(List.of(
                                SendListRequest.ListSection.builder()
                                        .title("Services")
                                        .rows(List.of(
                                                SendListRequest.ListRow.builder()
                                                        .id("svc-1")
                                                        .title("Track Order")
                                                        .description("Check delivery status")
                                                        .build()))
                                        .build()))
                        .build());

        assertThat(response).isNotNull();
        assertThat(response.isSuccessful()).isTrue();
    }

    // ── sendButtonMessage contract ────────────────────────────

    @Test
    @DisplayName("sendButtonMessage: must return successful response")
    void sendButtonMessageContract() {
        SendMessageResponse response = mockClient.sendButtonMessage(
                SendButtonRequest.builder()
                        .phoneNumberId("phone-id-001")
                        .recipientPhone("+2348012345678")
                        .bodyText("Rate your experience")
                        .buttons(List.of(
                                SendButtonRequest.ReplyButton.builder()
                                        .id("good").title("Good").build(),
                                SendButtonRequest.ReplyButton.builder()
                                        .id("bad").title("Bad").build()))
                        .build());

        assertThat(response).isNotNull();
        assertThat(response.isSuccessful()).isTrue();
    }

    // ── markMessageRead contract ──────────────────────────────

    @Test
    @DisplayName("markMessageRead: must never throw")
    void markMessageReadMustNotThrow() {
        assertThatNoException().isThrownBy(() ->
                mockClient.markMessageRead("phone-id-001", "wamid.test123"));
    }

    @Test
    @DisplayName("markMessageRead: must handle null messageId gracefully")
    void markMessageReadHandlesNull() {
        assertThatNoException().isThrownBy(() ->
                mockClient.markMessageRead("phone-id-001", null));
    }

    // ── getApprovedTemplates contract ─────────────────────────

    @Test
    @DisplayName("getApprovedTemplates: must return non-null list")
    void getApprovedTemplatesReturnsNonNull() {
        List<MessageTemplate> templates = mockClient.getApprovedTemplates("phone-id-001");
        assertThat(templates).isNotNull(); // may be empty but never null
    }

    @Test
    @DisplayName("getApprovedTemplates: all returned templates must have non-null name")
    void getApprovedTemplatesHaveNames() {
        List<MessageTemplate> templates = mockClient.getApprovedTemplates("phone-id-001");
        templates.forEach(t -> assertThat(t.getName()).isNotNull());
    }

    // ── verifyWebhookChallenge contract ───────────────────────

    @Test
    @DisplayName("verifyWebhookChallenge: must return the challenge string on success")
    void verifyWebhookChallengeReturnsChallenge() {
        String result = mockClient.verifyWebhookChallenge(
                "subscribe", "test-challenge-xyz", "dev-webhook-token");

        assertThat(result).isEqualTo("test-challenge-xyz");
    }

    // ── validateWebhookSignature contract ─────────────────────

    @Test
    @DisplayName("validateWebhookSignature: must return boolean (not throw) for any input")
    void validateWebhookSignatureReturnsBooleanNotThrows() {
        byte[] payload = "{\"test\":true}".getBytes();

        // Valid call
        assertThatNoException().isThrownBy(() ->
                mockClient.validateWebhookSignature(payload, "sha256=anyhex"));

        // Null signature
        assertThatNoException().isThrownBy(() ->
                mockClient.validateWebhookSignature(payload, null));

        // Empty payload
        assertThatNoException().isThrownBy(() ->
                mockClient.validateWebhookSignature(new byte[0], "sha256=anyhex"));
    }

    // ── SendMessageResponse.isSuccessful contract ─────────────

    @Test
    @DisplayName("SendMessageResponse.isSuccessful: true for 'sent' status")
    void isSuccessfulTrueForSent() {
        SendMessageResponse r = SendMessageResponse.builder().status("sent").build();
        assertThat(r.isSuccessful()).isTrue();
    }

    @Test
    @DisplayName("SendMessageResponse.isSuccessful: true for 'queued' status")
    void isSuccessfulTrueForQueued() {
        SendMessageResponse r = SendMessageResponse.builder().status("queued").build();
        assertThat(r.isSuccessful()).isTrue();
    }

    @Test
    @DisplayName("SendMessageResponse.isSuccessful: false for 'failed' status")
    void isSuccessfulFalseForFailed() {
        SendMessageResponse r = SendMessageResponse.builder().status("failed").build();
        assertThat(r.isSuccessful()).isFalse();
    }

    // ── Builder ───────────────────────────────────────────────

    private static WhatsAppBspClient buildMockClient() {
        AppProperties props = new AppProperties();
        props.setWhatsapp(new AppProperties.WhatsApp());
        props.getWhatsapp().setBspProvider("mock");
        props.getWhatsapp().setWebhookVerifyToken("dev-webhook-token");
        props.getWhatsapp().setWebhookSecret("dev-secret");
        return new MockBspClient(props);
    }
}
