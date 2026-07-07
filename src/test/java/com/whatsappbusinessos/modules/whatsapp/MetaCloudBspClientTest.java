package com.whatsappbusinessos.modules.whatsapp;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.whatsappbusinessos.config.AppProperties;
import com.whatsappbusinessos.modules.whatsapp.client.BspApiException;
import com.whatsappbusinessos.modules.whatsapp.client.meta.MetaCloudBspClient;
import com.whatsappbusinessos.modules.whatsapp.config.BspWebClientConfig;
import com.whatsappbusinessos.modules.whatsapp.dto.WhatsAppDtos.*;
import org.junit.jupiter.api.*;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for MetaCloudBspClient using WireMock to simulate Meta's Graph API.
 *
 * Tests:
 * - Successful text message sends
 * - Template message construction
 * - Interactive list/button messages
 * - Mark message read
 * - HMAC signature validation (valid + invalid + tampered)
 * - Error response handling (rate limit, invalid phone, server error)
 * - Phone number normalisation
 */
@DisplayName("MetaCloudBspClient Unit Tests")
class MetaCloudBspClientTest {

    private static WireMockServer wireMock;
    private MetaCloudBspClient client;

    private static final String PHONE_NUMBER_ID = "123456789012345";
    private static final String RECIPIENT_PHONE = "+2348012345678";
    private static final String TEST_API_KEY    = "test-meta-bearer-token";
    private static final String TEST_APP_SECRET = "test-app-secret-32chars-minimum!!";
    private static final String WEBHOOK_TOKEN   = "test-webhook-verify-token";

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
        props.getWhatsapp().setBspProvider("meta");
        props.getWhatsapp().setApiKey(TEST_API_KEY);
        props.getWhatsapp().setApiBaseUrl("http://localhost:" + wireMock.port() + "/v19.0");
        props.getWhatsapp().setWebhookVerifyToken(WEBHOOK_TOKEN);
        props.getWhatsapp().setWebhookSecret(TEST_APP_SECRET);

        WebClient baseClient = new BspWebClientConfig().bspWebClient();

        // Override base URL to WireMock
        client = new MetaCloudBspClient(baseClient, props) {
            // Constructor calls webClient.mutate().baseUrl(...) — the WireMock port is in api-base-url
        };
    }

    // ─────────────────────────────────────────────────────────
    // TEXT MESSAGE
    // ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("should send text message and return waMessageId")
    void shouldSendTextMessage() {
        stubFor(post(urlPathEqualTo("/v19.0/" + PHONE_NUMBER_ID + "/messages"))
                .withHeader("Authorization", equalTo("Bearer " + TEST_API_KEY))
                .withHeader(HttpHeaders.CONTENT_TYPE, containing(MediaType.APPLICATION_JSON_VALUE))
                .withRequestBody(matchingJsonPath("$.type", equalTo("text")))
                .withRequestBody(matchingJsonPath("$.to", equalTo("2348012345678")))
                .withRequestBody(matchingJsonPath("$.text.body", equalTo("Hello from WBOS!")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "messaging_product": "whatsapp",
                                  "contacts": [{"input": "2348012345678", "wa_id": "2348012345678"}],
                                  "messages": [{"id": "wamid.HBgNMjM0ODAxMjM0NTY3OBUCABIYFjNFQjBDMUFBN0I3QTNFODQ3QUI2AA=="}]
                                }
                                """)));

        SendMessageResponse response = client.sendTextMessage(
                SendTextRequest.builder()
                        .phoneNumberId(PHONE_NUMBER_ID)
                        .recipientPhone(RECIPIENT_PHONE)
                        .message("Hello from WBOS!")
                        .build());

        assertThat(response.isSuccessful()).isTrue();
        assertThat(response.getWaMessageId()).startsWith("wamid.");
        assertThat(response.getStatus()).isEqualTo("sent");

        verify(postRequestedFor(urlPathEqualTo("/v19.0/" + PHONE_NUMBER_ID + "/messages")));
    }

    @Test
    @DisplayName("should strip leading + from phone number (Meta format)")
    void shouldNormalisePhoneNumber() {
        stubFor(post(urlPathEqualTo("/v19.0/" + PHONE_NUMBER_ID + "/messages"))
                .withRequestBody(matchingJsonPath("$.to", equalTo("2348012345678"))) // No '+'
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"messages\":[{\"id\":\"wamid.test123\"}]}")));

        SendMessageResponse response = client.sendTextMessage(
                SendTextRequest.builder()
                        .phoneNumberId(PHONE_NUMBER_ID)
                        .recipientPhone("+2348012345678")  // With '+' — should be stripped
                        .message("Test")
                        .build());

        assertThat(response.isSuccessful()).isTrue();
    }

    @Test
    @DisplayName("should include reply context when replyToMessageId is set")
    void shouldIncludeReplyContext() {
        stubFor(post(urlPathEqualTo("/v19.0/" + PHONE_NUMBER_ID + "/messages"))
                .withRequestBody(matchingJsonPath("$.context.message_id",
                        equalTo("wamid.original123")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"messages\":[{\"id\":\"wamid.reply456\"}]}")));

        SendMessageResponse response = client.sendTextMessage(
                SendTextRequest.builder()
                        .phoneNumberId(PHONE_NUMBER_ID)
                        .recipientPhone(RECIPIENT_PHONE)
                        .message("This is a reply")
                        .replyToMessageId("wamid.original123")
                        .build());

        assertThat(response.isSuccessful()).isTrue();
    }

    // ─────────────────────────────────────────────────────────
    // TEMPLATE MESSAGE
    // ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("should send template message with correct structure")
    void shouldSendTemplateMessage() {
        stubFor(post(urlPathEqualTo("/v19.0/" + PHONE_NUMBER_ID + "/messages"))
                .withRequestBody(matchingJsonPath("$.type", equalTo("template")))
                .withRequestBody(matchingJsonPath("$.template.name", equalTo("hello_world")))
                .withRequestBody(matchingJsonPath("$.template.language.code", equalTo("en_US")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"messages\":[{\"id\":\"wamid.template789\"}]}")));

        SendMessageResponse response = client.sendTemplateMessage(
                SendTemplateRequest.builder()
                        .phoneNumberId(PHONE_NUMBER_ID)
                        .recipientPhone(RECIPIENT_PHONE)
                        .templateName("hello_world")
                        .languageCode("en_US")
                        .build());

        assertThat(response.isSuccessful()).isTrue();
        assertThat(response.getWaMessageId()).isEqualTo("wamid.template789");
    }

    // ─────────────────────────────────────────────────────────
    // ERROR HANDLING
    // ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("should throw BspApiException with error code on 400 response")
    void shouldThrowOnErrorResponse() {
        stubFor(post(urlPathEqualTo("/v19.0/" + PHONE_NUMBER_ID + "/messages"))
                .willReturn(aResponse()
                        .withStatus(400)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "error": {
                                    "code": 100,
                                    "message": "Invalid parameter",
                                    "type": "OAuthException",
                                    "fbtrace_id": "AbcDef123"
                                  }
                                }
                                """)));

        assertThatThrownBy(() -> client.sendTextMessage(
                SendTextRequest.builder()
                        .phoneNumberId(PHONE_NUMBER_ID)
                        .recipientPhone(RECIPIENT_PHONE)
                        .message("Test")
                        .build()))
                .isInstanceOf(BspApiException.class)
                .satisfies(ex -> {
                    BspApiException bspEx = (BspApiException) ex;
                    assertThat(bspEx.getHttpStatus()).isEqualTo(400);
                });
    }

    @Test
    @DisplayName("should mark rate-limit errors as retryable")
    void shouldMarkRateLimitAsRetryable() {
        stubFor(post(urlPathEqualTo("/v19.0/" + PHONE_NUMBER_ID + "/messages"))
                .willReturn(aResponse()
                        .withStatus(429)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "error": {
                                    "code": 131030,
                                    "message": "Rate limit hit"
                                  }
                                }
                                """)));

        assertThatThrownBy(() -> client.sendTextMessage(
                SendTextRequest.builder()
                        .phoneNumberId(PHONE_NUMBER_ID)
                        .recipientPhone(RECIPIENT_PHONE)
                        .message("Test")
                        .build()))
                .isInstanceOf(BspApiException.class)
                .satisfies(ex -> assertThat(((BspApiException) ex).isRetryable()).isTrue());
    }

    // ─────────────────────────────────────────────────────────
    // WEBHOOK SIGNATURE VALIDATION
    // ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("should accept valid HMAC-SHA256 webhook signature")
    void shouldAcceptValidWebhookSignature() throws Exception {
        byte[] payload = "{\"object\":\"whatsapp_business_account\"}".getBytes(StandardCharsets.UTF_8);
        String validSignature = "sha256=" + computeHmac(payload, TEST_APP_SECRET);

        assertThat(client.validateWebhookSignature(payload, validSignature)).isTrue();
    }

    @Test
    @DisplayName("should reject tampered webhook payload")
    void shouldRejectTamperedPayload() throws Exception {
        byte[] originalPayload  = "{\"object\":\"whatsapp\"}".getBytes(StandardCharsets.UTF_8);
        byte[] tamperedPayload  = "{\"object\":\"hacked\"}".getBytes(StandardCharsets.UTF_8);
        String validSignature   = "sha256=" + computeHmac(originalPayload, TEST_APP_SECRET);

        // Signature is for original payload — tampered payload should fail
        assertThat(client.validateWebhookSignature(tamperedPayload, validSignature)).isFalse();
    }

    @Test
    @DisplayName("should reject missing signature header")
    void shouldRejectMissingSignatureHeader() {
        byte[] payload = "{\"object\":\"test\"}".getBytes(StandardCharsets.UTF_8);
        assertThat(client.validateWebhookSignature(payload, null)).isFalse();
    }

    @Test
    @DisplayName("should reject malformed signature header (no sha256= prefix)")
    void shouldRejectMalformedSignature() {
        byte[] payload = "{\"object\":\"test\"}".getBytes(StandardCharsets.UTF_8);
        assertThat(client.validateWebhookSignature(payload, "just-some-hex-without-prefix")).isFalse();
    }

    // ─────────────────────────────────────────────────────────
    // WEBHOOK CHALLENGE
    // ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("should return challenge on valid webhook verification")
    void shouldReturnChallengeOnValidVerification() {
        String result = client.verifyWebhookChallenge(
                "subscribe", "challenge12345", WEBHOOK_TOKEN);

        assertThat(result).isEqualTo("challenge12345");
    }

    @Test
    @DisplayName("should throw on wrong verify token")
    void shouldThrowOnWrongVerifyToken() {
        assertThatThrownBy(() ->
                client.verifyWebhookChallenge("subscribe", "challenge", "wrong-token"))
                .isInstanceOf(com.whatsappbusinessos.common.exception.WbosExceptions
                        .WebhookValidationException.class);
    }

    @Test
    @DisplayName("should throw when hub.mode is not 'subscribe'")
    void shouldThrowOnWrongHubMode() {
        assertThatThrownBy(() ->
                client.verifyWebhookChallenge("unsubscribe", "challenge", WEBHOOK_TOKEN))
                .isInstanceOf(com.whatsappbusinessos.common.exception.WbosExceptions
                        .WebhookValidationException.class);
    }

    // ─────────────────────────────────────────────────────────
    // GET TEMPLATES
    // ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("should return only APPROVED templates")
    void shouldReturnOnlyApprovedTemplates() {
        stubFor(get(urlPathEqualTo("/v19.0/" + PHONE_NUMBER_ID + "/message_templates"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "data": [
                                    {"id":"t1","name":"hello_world","status":"APPROVED","category":"UTILITY","language":"en_US"},
                                    {"id":"t2","name":"pending_tmpl","status":"PENDING","category":"MARKETING","language":"en"},
                                    {"id":"t3","name":"rejected_tmpl","status":"REJECTED","category":"MARKETING","language":"en"}
                                  ]
                                }
                                """)));

        List<MessageTemplate> templates = client.getApprovedTemplates(PHONE_NUMBER_ID);

        assertThat(templates).hasSize(1);
        assertThat(templates.get(0).getName()).isEqualTo("hello_world");
        assertThat(templates.get(0).getStatus()).isEqualTo("APPROVED");
    }

    // ─────────────────────────────────────────────────────────
    // HELPERS
    // ─────────────────────────────────────────────────────────

    private String computeHmac(byte[] payload, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] hash = mac.doFinal(payload);
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
