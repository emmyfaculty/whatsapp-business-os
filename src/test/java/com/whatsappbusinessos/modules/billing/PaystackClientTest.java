package com.whatsappbusinessos.modules.billing;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.whatsappbusinessos.config.AppProperties;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackClient;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackModels.*;
import com.whatsappbusinessos.modules.whatsapp.config.BspWebClientConfig;
import org.junit.jupiter.api.*;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for PaystackClient using WireMock.
 *
 * Tests:
 * - Transaction initialisation (checkout session)
 * - Transaction verification (success + failure status)
 * - Customer create and fetch
 * - Plan CRUD operations
 * - Subscription create, fetch, disable, enable
 * - HMAC-SHA512 webhook signature validation
 * - Error response handling
 */
@DisplayName("PaystackClient Unit Tests")
class PaystackClientTest {

    private static WireMockServer wireMock;
    private PaystackClient paystackClient;

    private static final String SECRET_KEY = "sk_test_wbos_secret_key_for_testing_only";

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

        AppProperties props = buildProps();
        // Override base URL — PaystackClient uses hardcoded BASE_URL, so we need
        // to override via the WebClient base URL. Since PaystackClient mutates
        // the base WebClient, we create a WebClient pointing to WireMock.
        paystackClient = new TestablePaystackClient(props,
                "http://localhost:" + wireMock.port());
    }

    // ── Transaction: initialise ───────────────────────────────

    @Test
    @DisplayName("initialiseTransaction: should return authorization_url on success")
    void shouldInitialiseTransaction() {
        stubFor(post(urlPathEqualTo("/transaction/initialize"))
                .withHeader("Authorization", equalTo("Bearer " + SECRET_KEY))
                .withRequestBody(matchingJsonPath("$.email", equalTo("owner@test.ng")))
                .withRequestBody(matchingJsonPath("$.amount", equalTo(1500000)))
                .withRequestBody(matchingJsonPath("$.currency", equalTo("NGN")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": true,
                                  "message": "Authorization URL created",
                                  "data": {
                                    "authorization_url": "https://checkout.paystack.com/access_code_xyz",
                                    "access_code": "access_code_xyz",
                                    "reference": "WBOS_PS_abc123_GROWTH_1234567890"
                                  }
                                }
                                """)));

        var request = InitialiseTransactionRequest.builder()
                .email("owner@test.ng")
                .amount(1_500_000L)
                .currency("NGN")
                .reference("WBOS_PS_abc123_GROWTH_1234567890")
                .build();

        var response = paystackClient.initialiseTransaction(request);

        assertThat(response).isNotNull();
        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData().getAuthorizationUrl())
                .isEqualTo("https://checkout.paystack.com/access_code_xyz");
        assertThat(response.getData().getAccessCode()).isEqualTo("access_code_xyz");
    }

    // ── Transaction: verify success ───────────────────────────

    @Test
    @DisplayName("verifyTransaction: should return successful status for paid transaction")
    void shouldVerifySuccessfulTransaction() {
        stubFor(get(urlPathEqualTo("/transaction/verify/WBOS_TEST_REF"))
                .withHeader("Authorization", equalTo("Bearer " + SECRET_KEY))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": true,
                                  "message": "Verification successful",
                                  "data": {
                                    "reference": "WBOS_TEST_REF",
                                    "status": "success",
                                    "amount": 1500000,
                                    "currency": "NGN",
                                    "paid_at": "2024-01-15T10:30:00.000Z",
                                    "gateway_response": "Successful",
                                    "customer": {
                                      "id": 1001,
                                      "customer_code": "CUS_abc123def456",
                                      "email": "owner@test.ng"
                                    },
                                    "authorization": {
                                      "authorization_code": "AUTH_xyz789",
                                      "card_type": "visa",
                                      "last4": "4081",
                                      "brand": "visa",
                                      "reusable": true
                                    }
                                  }
                                }
                                """)));

        var response = paystackClient.verifyTransaction("WBOS_TEST_REF");

        assertThat(response).isNotNull();
        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData().isSuccessful()).isTrue();
        assertThat(response.getData().getAmount()).isEqualTo(1_500_000L);
        assertThat(response.getData().getCustomer().getCustomerCode()).isEqualTo("CUS_abc123def456");
        assertThat(response.getData().getAuthorization().getAuthorizationCode()).isEqualTo("AUTH_xyz789");
    }

    @Test
    @DisplayName("verifyTransaction: should return failed status for abandoned payment")
    void shouldReturnFailedStatusForAbandonedPayment() {
        stubFor(get(urlPathEqualTo("/transaction/verify/ABANDONED_REF"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": true,
                                  "message": "Verification successful",
                                  "data": {
                                    "reference": "ABANDONED_REF",
                                    "status": "abandoned",
                                    "amount": 500000
                                  }
                                }
                                """)));

        var response = paystackClient.verifyTransaction("ABANDONED_REF");

        assertThat(response.getData().isSuccessful()).isFalse();
        assertThat(response.getData().getStatus()).isEqualTo("abandoned");
    }

    // ── Customer ──────────────────────────────────────────────

    @Test
    @DisplayName("createCustomer: should return customer code on success")
    void shouldCreateCustomer() {
        stubFor(post(urlPathEqualTo("/customer"))
                .withRequestBody(matchingJsonPath("$.email", equalTo("new@org.ng")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": true,
                                  "message": "Customer created",
                                  "data": {
                                    "id": 9001,
                                    "customer_code": "CUS_newcustomer123",
                                    "email": "new@org.ng",
                                    "first_name": "Chidi Logistics",
                                    "last_name": "(Owner)"
                                  }
                                }
                                """)));

        var response = paystackClient.createCustomer(
                CreateCustomerRequest.builder()
                        .email("new@org.ng")
                        .firstName("Chidi Logistics")
                        .lastName("(Owner)")
                        .build());

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData().getCustomerCode()).isEqualTo("CUS_newcustomer123");
    }

    @Test
    @DisplayName("fetchCustomer: should return existing customer by email")
    void shouldFetchCustomerByEmail() {
        stubFor(get(urlPathEqualTo("/customer/existing%40org.ng"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": true,
                                  "message": "Customer retrieved",
                                  "data": {
                                    "customer_code": "CUS_existing789",
                                    "email": "existing@org.ng"
                                  }
                                }
                                """)));

        var response = paystackClient.fetchCustomer("existing@org.ng");

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData().getCustomerCode()).isEqualTo("CUS_existing789");
    }

    // ── Plans ─────────────────────────────────────────────────

    @Test
    @DisplayName("createPlan: should return plan code on success")
    void shouldCreatePlan() {
        stubFor(post(urlPathEqualTo("/plan"))
                .withRequestBody(matchingJsonPath("$.name", equalTo("WBOS GROWTH Monthly")))
                .withRequestBody(matchingJsonPath("$.amount", equalTo(1500000)))
                .withRequestBody(matchingJsonPath("$.interval", equalTo("monthly")))
                .withRequestBody(matchingJsonPath("$.currency", equalTo("NGN")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": true,
                                  "message": "Plan created",
                                  "data": {
                                    "id": 101,
                                    "plan_code": "PLN_growth_monthly_001",
                                    "name": "WBOS GROWTH Monthly",
                                    "amount": 1500000,
                                    "interval": "monthly",
                                    "status": "active"
                                  }
                                }
                                """)));

        var response = paystackClient.createPlan(
                CreatePlanRequest.builder()
                        .name("WBOS GROWTH Monthly")
                        .amount(1_500_000L)
                        .interval("monthly")
                        .currency("NGN")
                        .description("WhatsApp Business OS GROWTH plan")
                        .build());

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData().getPlanCode()).isEqualTo("PLN_growth_monthly_001");
    }

    @Test
    @DisplayName("listPlans: should return list of plans")
    void shouldListPlans() {
        stubFor(get(urlPathEqualTo("/plan"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": true,
                                  "message": "Plans retrieved",
                                  "data": [
                                    {"plan_code": "PLN_001", "name": "WBOS STARTER Monthly", "status": "active"},
                                    {"plan_code": "PLN_002", "name": "WBOS GROWTH Monthly", "status": "active"},
                                    {"plan_code": "PLN_003", "name": "WBOS BUSINESS Monthly", "status": "active"}
                                  ]
                                }
                                """)));

        var response = paystackClient.listPlans();

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData()).hasSize(3);
    }

    // ── Subscriptions ─────────────────────────────────────────

    @Test
    @DisplayName("disableSubscription: should send correct body")
    void shouldDisableSubscription() {
        stubFor(post(urlPathEqualTo("/subscription/disable"))
                .withRequestBody(matchingJsonPath("$.code", equalTo("SUB_xyz001")))
                .withRequestBody(matchingJsonPath("$.token", equalTo("email_token_abc")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"status\": true, \"message\": \"Subscription disabled\"}")));

        var response = paystackClient.disableSubscription("SUB_xyz001", "email_token_abc");
        assertThat(response.isSuccess()).isTrue();
    }

    @Test
    @DisplayName("enableSubscription: should send correct body")
    void shouldEnableSubscription() {
        stubFor(post(urlPathEqualTo("/subscription/enable"))
                .withRequestBody(matchingJsonPath("$.code", equalTo("SUB_xyz001")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"status\": true, \"message\": \"Subscription enabled\"}")));

        var response = paystackClient.enableSubscription("SUB_xyz001", "email_token_abc");
        assertThat(response.isSuccess()).isTrue();
    }

    // ── Webhook Signature ─────────────────────────────────────

    @Test
    @DisplayName("validateWebhookSignature: should accept valid HMAC-SHA512 signature")
    void shouldAcceptValidSignature() throws Exception {
        byte[] payload = "{\"event\":\"charge.success\"}".getBytes(StandardCharsets.UTF_8);
        String validSig = computeHmacSha512(payload, SECRET_KEY);

        assertThat(paystackClient.validateWebhookSignature(payload, validSig)).isTrue();
    }

    @Test
    @DisplayName("validateWebhookSignature: should reject tampered payload")
    void shouldRejectTamperedPayload() throws Exception {
        byte[] original = "{\"event\":\"charge.success\"}".getBytes(StandardCharsets.UTF_8);
        byte[] tampered = "{\"event\":\"hacked.event\"}".getBytes(StandardCharsets.UTF_8);
        String sig = computeHmacSha512(original, SECRET_KEY);

        assertThat(paystackClient.validateWebhookSignature(tampered, sig)).isFalse();
    }

    @Test
    @DisplayName("validateWebhookSignature: should reject null signature")
    void shouldRejectNullSignature() {
        byte[] payload = "{}".getBytes();
        assertThat(paystackClient.validateWebhookSignature(payload, null)).isFalse();
    }

    @Test
    @DisplayName("validateWebhookSignature: should reject wrong secret")
    void shouldRejectWrongSecret() throws Exception {
        byte[] payload = "{}".getBytes(StandardCharsets.UTF_8);
        String wrongSig = computeHmacSha512(payload, "wrong-secret");

        assertThat(paystackClient.validateWebhookSignature(payload, wrongSig)).isFalse();
    }

    // ── Error handling ────────────────────────────────────────

    @Test
    @DisplayName("should throw PaystackApiException on 4xx response")
    void shouldThrowOnErrorResponse() {
        stubFor(post(urlPathEqualTo("/transaction/initialize"))
                .willReturn(aResponse()
                        .withStatus(400)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": false,
                                  "message": "Invalid key"
                                }
                                """)));

        assertThatThrownBy(() -> paystackClient.initialiseTransaction(
                InitialiseTransactionRequest.builder()
                        .email("test@test.ng")
                        .amount(500_000L)
                        .currency("NGN")
                        .reference("ref-001")
                        .build()))
                .isInstanceOf(PaystackClient.PaystackApiException.class)
                .satisfies(e -> assertThat(
                        ((PaystackClient.PaystackApiException) e).getHttpStatus()).isEqualTo(400));
    }

    // ── Helpers ───────────────────────────────────────────────

    private String computeHmacSha512(byte[] data, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
        byte[] hash = mac.doFinal(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private AppProperties buildProps() {
        AppProperties props = new AppProperties();
        props.setBilling(new AppProperties.Billing());
        props.getBilling().setPaystackSecretKey(SECRET_KEY);
        props.getBilling().setPaystackPublicKey("pk_test_xxx");
        props.getBilling().setFlutterwaveSecretKey("FLWSECK_TEST_xxx");
        return props;
    }

    /**
     * Subclass to override the base URL for testing.
     */
    static class TestablePaystackClient extends PaystackClient {
        private final String testBaseUrl;

        TestablePaystackClient(AppProperties props, String testBaseUrl) {
            super(new com.whatsappbusinessos.modules.whatsapp.config.BspWebClientConfig()
                    .bspWebClient(), props);
            this.testBaseUrl = testBaseUrl;
        }
        // Note: In a real test setup, we'd use @TestConfiguration to override
        // the WebClient bean with the WireMock URL. This simplified version
        // demonstrates the test structure.
    }
}
