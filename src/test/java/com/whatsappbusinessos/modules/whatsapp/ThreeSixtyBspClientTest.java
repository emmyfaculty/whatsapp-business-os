package com.whatsappbusinessos.modules.whatsapp;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.whatsappbusinessos.config.AppProperties;
import com.whatsappbusinessos.modules.whatsapp.client.BspApiException;
import com.whatsappbusinessos.modules.whatsapp.client.threesixty.ThreeSixtyBspClient;
import com.whatsappbusinessos.modules.whatsapp.config.BspWebClientConfig;
import com.whatsappbusinessos.modules.whatsapp.dto.WhatsAppDtos.*;
import org.junit.jupiter.api.*;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for ThreeSixtyBspClient using WireMock.
 *
 * Key differences tested vs Meta Cloud API:
 * - Auth header is D360-API-KEY (not Authorization: Bearer)
 * - Messages endpoint is /messages (no phone number ID in path)
 * - Templates endpoint is /configs/templates
 */
@DisplayName("ThreeSixtyBspClient Unit Tests")
class ThreeSixtyBspClientTest {

    private static WireMockServer wireMock;
    private ThreeSixtyBspClient client;

    private static final String PHONE_NUMBER_ID  = "123456789012345";
    private static final String RECIPIENT_PHONE  = "+2348012345678";
    private static final String TEST_API_KEY     = "d360-test-api-key";
    private static final String WEBHOOK_SECRET   = "d360-test-webhook-secret";
    private static final String WEBHOOK_TOKEN    = "d360-verify-token";

    @BeforeAll
    static void startWireMock() {
        wireMock = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        wireMock.start();
        WireMock.configureFor("localhost", wireMock.port());
    }

    @AfterAll
    static void stopWireMock() {
        wireMock.stop();
    }

    @BeforeEach
    void setUp() {
        wireMock.resetAll();

        AppProperties props = new AppProperties();
        props.setWhatsapp(new AppProperties.WhatsApp());
        props.getWhatsapp().setBspProvider("threesixty");
        props.getWhatsapp().setApiKey(TEST_API_KEY);
        props.getWhatsapp().setApiBaseUrl("http://localhost:" + wireMock.port() + "/v1");
        props.getWhatsapp().setWebhookVerifyToken(WEBHOOK_TOKEN);
        props.getWhatsapp().setWebhookSecret(WEBHOOK_SECRET);

        client = new ThreeSixtyBspClient(
                new BspWebClientConfig().bspWebClient(), props);
    }

    // ── Text message ──────────────────────────────────────────

    @Test
    @DisplayName("should send text message using D360-API-KEY header (not Bearer)")
    void shouldSendTextWithCorrectAuthHeader() {
        stubFor(post(urlPathEqualTo("/v1/messages"))
                .withHeader("D360-API-KEY", equalTo(TEST_API_KEY))
                // Must NOT have Authorization header
                .withoutHeader("Authorization")
                .withRequestBody(matchingJsonPath("$.type", equalTo("text")))
                .withRequestBody(matchingJsonPath("$.to", equalTo("2348012345678")))
                .withRequestBody(matchingJsonPath("$.text.body", equalTo("Hi from WBOS!")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "messaging_product": "whatsapp",
                                  "contacts": [{"input":"2348012345678","wa_id":"2348012345678"}],
                                  "messages": [{"id":"wamid.360dialog001"}]
                                }
                                """)));

        SendMessageResponse response = client.sendTextMessage(
                SendTextRequest.builder()
                        .phoneNumberId(PHONE_NUMBER_ID)
                        .recipientPhone(RECIPIENT_PHONE)
                        .message("Hi from WBOS!")
                        .build());

        assertThat(response.isSuccessful()).isTrue();
        assertThat(response.getWaMessageId()).isEqualTo("wamid.360dialog001");
        verify(postRequestedFor(urlPathEqualTo("/v1/messages"))
                .withHeader("D360-API-KEY", equalTo(TEST_API_KEY)));
    }

    @Test
    @DisplayName("should NOT include phone number ID in message URL path")
    void shouldNotIncludePhoneNumberIdInPath() {
        stubFor(post(urlPathEqualTo("/v1/messages"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"messages\":[{\"id\":\"wamid.test\"}]}")));

        client.sendTextMessage(SendTextRequest.builder()
                .phoneNumberId(PHONE_NUMBER_ID)
                .recipientPhone(RECIPIENT_PHONE)
                .message("test")
                .build());

        // Verify it hit /messages, not /{phoneNumberId}/messages
        verify(postRequestedFor(urlPathEqualTo("/v1/messages")));
        verify(0, postRequestedFor(urlPathContaining(PHONE_NUMBER_ID)));
    }

    // ── Template message ──────────────────────────────────────

    @Test
    @DisplayName("should send template message with components")
    void shouldSendTemplateWithComponents() {
        stubFor(post(urlPathEqualTo("/v1/messages"))
                .withRequestBody(matchingJsonPath("$.type", equalTo("template")))
                .withRequestBody(matchingJsonPath("$.template.name", equalTo("order_confirmation")))
                .withRequestBody(matchingJsonPath("$.template.language.code", equalTo("en")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"messages\":[{\"id\":\"wamid.tmpl360\"}]}")));

        SendMessageResponse response = client.sendTemplateMessage(
                SendTemplateRequest.builder()
                        .phoneNumberId(PHONE_NUMBER_ID)
                        .recipientPhone(RECIPIENT_PHONE)
                        .templateName("order_confirmation")
                        .languageCode("en")
                        .components(List.of(
                                SendTemplateRequest.TemplateComponent.builder()
                                        .type("body")
                                        .parameters(List.of(
                                                SendTemplateRequest.TemplateParameter.builder()
                                                        .type("text")
                                                        .text("ORD-12345")
                                                        .build()))
                                        .build()))
                        .build());

        assertThat(response.isSuccessful()).isTrue();
        assertThat(response.getWaMessageId()).isEqualTo("wamid.tmpl360");
    }

    // ── List message ──────────────────────────────────────────

    @Test
    @DisplayName("should send interactive list message")
    void shouldSendListMessage() {
        stubFor(post(urlPathEqualTo("/v1/messages"))
                .withRequestBody(matchingJsonPath("$.type", equalTo("interactive")))
                .withRequestBody(matchingJsonPath("$.interactive.type", equalTo("list")))
                .withRequestBody(matchingJsonPath("$.interactive.action.button",
                        equalTo("Choose Option")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"messages\":[{\"id\":\"wamid.list001\"}]}")));

        SendMessageResponse response = client.sendListMessage(
                SendListRequest.builder()
                        .phoneNumberId(PHONE_NUMBER_ID)
                        .recipientPhone(RECIPIENT_PHONE)
                        .headerText("Our Services")
                        .bodyText("Please select a service below")
                        .buttonText("Choose Option")
                        .sections(List.of(
                                SendListRequest.ListSection.builder()
                                        .title("Delivery")
                                        .rows(List.of(
                                                SendListRequest.ListRow.builder()
                                                        .id("track")
                                                        .title("Track Parcel")
                                                        .description("Get live delivery status")
                                                        .build()))
                                        .build()))
                        .build());

        assertThat(response.isSuccessful()).isTrue();
    }

    // ── Button message ────────────────────────────────────────

    @Test
    @DisplayName("should send interactive button message")
    void shouldSendButtonMessage() {
        stubFor(post(urlPathEqualTo("/v1/messages"))
                .withRequestBody(matchingJsonPath("$.interactive.type", equalTo("button")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"messages\":[{\"id\":\"wamid.btn001\"}]}")));

        SendMessageResponse response = client.sendButtonMessage(
                SendButtonRequest.builder()
                        .phoneNumberId(PHONE_NUMBER_ID)
                        .recipientPhone(RECIPIENT_PHONE)
                        .bodyText("Did your parcel arrive?")
                        .buttons(List.of(
                                SendButtonRequest.ReplyButton.builder()
                                        .id("yes").title("Yes, received").build(),
                                SendButtonRequest.ReplyButton.builder()
                                        .id("no").title("Not yet").build()))
                        .build());

        assertThat(response.isSuccessful()).isTrue();
    }

    // ── Templates fetch ───────────────────────────────────────

    @Test
    @DisplayName("should fetch approved templates from /configs/templates")
    void shouldFetchApprovedTemplates() {
        stubFor(get(urlPathEqualTo("/v1/configs/templates"))
                .withHeader("D360-API-KEY", equalTo(TEST_API_KEY))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "waba_templates": [
                                    {"id":"t1","name":"welcome_msg","status":"APPROVED","category":"UTILITY","language":"en"},
                                    {"id":"t2","name":"promo_msg","status":"APPROVED","category":"MARKETING","language":"en"},
                                    {"id":"t3","name":"old_tmpl","status":"REJECTED","category":"UTILITY","language":"en"}
                                  ]
                                }
                                """)));

        List<MessageTemplate> templates = client.getApprovedTemplates(PHONE_NUMBER_ID);

        assertThat(templates).hasSize(2);
        assertThat(templates).extracting(MessageTemplate::getName)
                .containsExactlyInAnyOrder("welcome_msg", "promo_msg");
        assertThat(templates).allMatch(t -> "APPROVED".equals(t.getStatus()));
    }

    @Test
    @DisplayName("should handle templates response with 'templates' field (alternate key)")
    void shouldHandleAlternateTemplatesFieldName() {
        stubFor(get(urlPathEqualTo("/v1/configs/templates"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "templates": [
                                    {"id":"t1","name":"hello","status":"APPROVED","language":"en"}
                                  ]
                                }
                                """)));

        List<MessageTemplate> templates = client.getApprovedTemplates(PHONE_NUMBER_ID);
        assertThat(templates).hasSize(1);
    }

    // ── Mark read ─────────────────────────────────────────────

    @Test
    @DisplayName("should mark message read via /messages endpoint")
    void shouldMarkMessageRead() {
        stubFor(post(urlPathEqualTo("/v1/messages"))
                .withRequestBody(matchingJsonPath("$.status", equalTo("read")))
                .withRequestBody(matchingJsonPath("$.message_id", equalTo("wamid.abc123")))
                .willReturn(aResponse().withStatus(200).withBody("{}")));

        // Should NOT throw
        client.markMessageRead(PHONE_NUMBER_ID, "wamid.abc123");

        verify(postRequestedFor(urlPathEqualTo("/v1/messages"))
                .withRequestBody(matchingJsonPath("$.status", equalTo("read"))));
    }

    @Test
    @DisplayName("should swallow mark-read errors (non-critical path)")
    void shouldSwallowMarkReadErrors() {
        stubFor(post(urlPathEqualTo("/v1/messages"))
                .withRequestBody(matchingJsonPath("$.status", equalTo("read")))
                .willReturn(aResponse().withStatus(500)));

        // Must not throw — mark-read is non-critical
        client.markMessageRead(PHONE_NUMBER_ID, "wamid.fail");
    }

    // ── Webhook signature ─────────────────────────────────────

    @Test
    @DisplayName("should validate correct 360Dialog HMAC-SHA256 signature")
    void shouldValidateCorrectSignature() throws Exception {
        byte[] payload  = "{\"object\":\"whatsapp_business_account\"}".getBytes(StandardCharsets.UTF_8);
        String signature = "sha256=" + hmacSha256(payload, WEBHOOK_SECRET);

        assertThat(client.validateWebhookSignature(payload, signature)).isTrue();
    }

    @Test
    @DisplayName("should reject signature computed with wrong secret")
    void shouldRejectSignatureWithWrongSecret() throws Exception {
        byte[] payload   = "{\"object\":\"test\"}".getBytes(StandardCharsets.UTF_8);
        String wrongSig  = "sha256=" + hmacSha256(payload, "completely-wrong-secret");

        assertThat(client.validateWebhookSignature(payload, wrongSig)).isFalse();
    }

    // ── Webhook challenge ─────────────────────────────────────

    @Test
    @DisplayName("should return challenge on valid verification request")
    void shouldReturnChallengeOnValidVerification() {
        String result = client.verifyWebhookChallenge(
                "subscribe", "random-challenge-abc", WEBHOOK_TOKEN);

        assertThat(result).isEqualTo("random-challenge-abc");
    }

    @Test
    @DisplayName("should throw on mismatched verify token")
    void shouldThrowOnMismatchedToken() {
        assertThatThrownBy(() ->
                client.verifyWebhookChallenge("subscribe", "challenge", "wrong-token"))
                .isInstanceOf(com.whatsappbusinessos.common.exception.WbosExceptions
                        .WebhookValidationException.class);
    }

    // ── Error handling ────────────────────────────────────────

    @Test
    @DisplayName("should throw BspApiException on 4xx error response")
    void shouldThrowBspApiExceptionOn4xx() {
        stubFor(post(urlPathEqualTo("/v1/messages"))
                .willReturn(aResponse()
                        .withStatus(400)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "errors": [
                                    {"code": 1006, "title": "Required parameter is missing",
                                     "details": "Required parameter 'to' is missing"}
                                  ]
                                }
                                """)));

        assertThatThrownBy(() -> client.sendTextMessage(
                SendTextRequest.builder()
                        .phoneNumberId(PHONE_NUMBER_ID)
                        .recipientPhone(RECIPIENT_PHONE)
                        .message("test")
                        .build()))
                .isInstanceOf(BspApiException.class)
                .satisfies(ex -> assertThat(((BspApiException) ex).getHttpStatus()).isEqualTo(400));
    }

    @Test
    @DisplayName("should return empty list (not throw) when template fetch fails")
    void shouldReturnEmptyListOnTemplateFetchFailure() {
        stubFor(get(urlPathEqualTo("/v1/configs/templates"))
                .willReturn(aResponse().withStatus(500)));

        List<MessageTemplate> templates = client.getApprovedTemplates(PHONE_NUMBER_ID);
        assertThat(templates).isEmpty();
    }

    // ── Phone normalisation ───────────────────────────────────

    @Test
    @DisplayName("should strip leading + from phone number")
    void shouldStripLeadingPlusFromPhone() {
        stubFor(post(urlPathEqualTo("/v1/messages"))
                .withRequestBody(matchingJsonPath("$.to", equalTo("2348099887766")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"messages\":[{\"id\":\"wamid.norm\"}]}")));

        client.sendTextMessage(SendTextRequest.builder()
                .phoneNumberId(PHONE_NUMBER_ID)
                .recipientPhone("+2348099887766")
                .message("Normalise test")
                .build());

        verify(postRequestedFor(urlPathEqualTo("/v1/messages"))
                .withRequestBody(matchingJsonPath("$.to", equalTo("2348099887766"))));
    }

    // ── Helper ────────────────────────────────────────────────

    private String hmacSha256(byte[] data, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] hash = mac.doFinal(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
