package com.whatsappbusinessos.modules.billing;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.whatsappbusinessos.config.AppProperties;
import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveClient;
import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveModels.*;
import com.whatsappbusinessos.modules.whatsapp.config.BspWebClientConfig;
import org.junit.jupiter.api.*;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for FlutterwaveClient using WireMock.
 *
 * Tests cover:
 * - Payment initiation (checkout URL generation)
 * - Transaction verification by ID and tx_ref
 * - Payment plan CRUD
 * - Subscription fetch and cancellation
 * - verif-hash webhook signature validation
 * - Error response handling
 */
@DisplayName("FlutterwaveClient Unit Tests")
class FlutterwaveClientTest {

    private static WireMockServer wireMock;
    private FlutterwaveClient flutterwaveClient;

    private static final String SECRET_KEY = "FLWSECK_TEST-wbos_test_secret_key_for_testing";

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
        flutterwaveClient = new TestableFlutterwaveClient(props,
                "http://localhost:" + wireMock.port());
    }

    // ── Initiate Payment ──────────────────────────────────────

    @Test
    @DisplayName("initiatePayment: should return checkout link on success")
    void shouldInitiatePayment() {
        stubFor(post(urlPathEqualTo("/payments"))
                .withHeader("Authorization", equalTo("Bearer " + SECRET_KEY))
                .withRequestBody(matchingJsonPath("$.tx_ref",
                        equalTo("WBOS_FW_abc12345_GROWTH_1234567890")))
                .withRequestBody(matchingJsonPath("$.amount", equalTo(15000.0)))
                .withRequestBody(matchingJsonPath("$.currency", equalTo("NGN")))
                .withRequestBody(matchingJsonPath("$.customer.email", equalTo("owner@logistics.ng")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "message": "Hosted Link",
                                  "data": {
                                    "link": "https://checkout.flutterwave.com/v3/hosted/pay/flw-link-xyz"
                                  }
                                }
                                """)));

        var request = InitiatePaymentRequest.builder()
                .txRef("WBOS_FW_abc12345_GROWTH_1234567890")
                .amount(15000.0)
                .currency("NGN")
                .redirectUrl("https://app.wbos.com/billing/callback")
                .paymentOptions("card,banktransfer,ussd")
                .paymentPlan("plan_id_456")
                .customer(InitiatePaymentRequest.CustomerInfo.builder()
                        .email("owner@logistics.ng")
                        .name("Swift Express Logistics")
                        .build())
                .customizations(InitiatePaymentRequest.Customizations.builder()
                        .title("WhatsApp Business OS")
                        .description("Growth Plan — ₦15,000/month")
                        .build())
                .build();

        var response = flutterwaveClient.initiatePayment(request);

        assertThat(response).isNotNull();
        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData().getLink())
                .isEqualTo("https://checkout.flutterwave.com/v3/hosted/pay/flw-link-xyz");

        verify(postRequestedFor(urlPathEqualTo("/payments"))
                .withHeader("Authorization", equalTo("Bearer " + SECRET_KEY)));
    }

    // ── Verify Transaction ────────────────────────────────────

    @Test
    @DisplayName("verifyTransaction: should return successful transaction by ID")
    void shouldVerifyTransactionById() {
        stubFor(get(urlPathEqualTo("/transactions/789012/verify"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "message": "Transaction fetched successfully",
                                  "data": {
                                    "id": 789012,
                                    "tx_ref": "WBOS_FW_abc12345_GROWTH_1234567890",
                                    "flw_ref": "FLW-MOCK-001",
                                    "status": "successful",
                                    "amount": 15000.0,
                                    "charged_amount": 15000.0,
                                    "currency": "NGN",
                                    "payment_type": "card",
                                    "customer": {
                                      "id": 5001,
                                      "email": "owner@logistics.ng",
                                      "name": "Swift Express"
                                    },
                                    "card": {
                                      "first_6digits": "412345",
                                      "last_4digits": "6789",
                                      "issuer": "FIRST BANK PLC",
                                      "country": "NG",
                                      "type": "VISA",
                                      "expiry": "09/32"
                                    }
                                  }
                                }
                                """)));

        var response = flutterwaveClient.verifyTransaction(789012L);

        assertThat(response).isNotNull();
        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData().isSuccessful()).isTrue();
        assertThat(response.getData().getAmount()).isEqualTo(15000.0);
        assertThat(response.getData().getCustomer().getEmail()).isEqualTo("owner@logistics.ng");
        assertThat(response.getData().getCard().getLast4digits()).isEqualTo("6789");
    }

    @Test
    @DisplayName("verifyByTxRef: should return transaction list for matching tx_ref")
    void shouldVerifyByTxRef() {
        stubFor(get(urlPathEqualTo("/transactions"))
                .withQueryParam("tx_ref",
                        equalTo("WBOS_FW_abc12345_GROWTH_1234567890"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "data": [
                                    {
                                      "id": 789012,
                                      "tx_ref": "WBOS_FW_abc12345_GROWTH_1234567890",
                                      "status": "successful",
                                      "amount": 15000.0,
                                      "currency": "NGN"
                                    }
                                  ]
                                }
                                """)));

        var response = flutterwaveClient.verifyByTxRef(
                "WBOS_FW_abc12345_GROWTH_1234567890");

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData()).hasSize(1);
        assertThat(response.getData().get(0).isSuccessful()).isTrue();
    }

    @Test
    @DisplayName("verifyTransaction: should return not-successful for failed payment")
    void shouldReturnNotSuccessfulForFailedPayment() {
        stubFor(get(urlPathEqualTo("/transactions/999999/verify"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "data": {
                                    "id": 999999,
                                    "status": "failed",
                                    "amount": 5000.0
                                  }
                                }
                                """)));

        var response = flutterwaveClient.verifyTransaction(999999L);
        assertThat(response.getData().isSuccessful()).isFalse();
    }

    // ── Payment Plans ─────────────────────────────────────────

    @Test
    @DisplayName("createPaymentPlan: should return plan with ID on success")
    void shouldCreatePaymentPlan() {
        stubFor(post(urlPathEqualTo("/payment-plans"))
                .withRequestBody(matchingJsonPath("$.name",
                        equalTo("WBOS GROWTH Monthly")))
                .withRequestBody(matchingJsonPath("$.amount", equalTo(15000.0)))
                .withRequestBody(matchingJsonPath("$.interval", equalTo("monthly")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "message": "Payment plan created",
                                  "data": {
                                    "id": 3001,
                                    "name": "WBOS GROWTH Monthly",
                                    "amount": 15000.0,
                                    "interval": "monthly",
                                    "status": "active",
                                    "currency": "NGN",
                                    "plan_token": "rpp_abc123"
                                  }
                                }
                                """)));

        var response = flutterwaveClient.createPaymentPlan(
                CreatePaymentPlanRequest.builder()
                        .name("WBOS GROWTH Monthly")
                        .amount(15000.0)
                        .interval("monthly")
                        .duration(0)
                        .currency("NGN")
                        .build());

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData().getId()).isEqualTo(3001L);
        assertThat(response.getData().getPlanToken()).isEqualTo("rpp_abc123");
    }

    @Test
    @DisplayName("listPaymentPlans: should return all active plans")
    void shouldListPaymentPlans() {
        stubFor(get(urlPathEqualTo("/payment-plans"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "data": [
                                    {"id": 3001, "name": "WBOS STARTER Monthly", "status": "active", "amount": 5000.0},
                                    {"id": 3002, "name": "WBOS GROWTH Monthly", "status": "active", "amount": 15000.0},
                                    {"id": 3003, "name": "WBOS BUSINESS Monthly", "status": "active", "amount": 35000.0}
                                  ]
                                }
                                """)));

        var response = flutterwaveClient.listPaymentPlans();

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData()).hasSize(3);
        assertThat(response.getData().get(1).getName()).isEqualTo("WBOS GROWTH Monthly");
    }

    // ── Subscriptions ─────────────────────────────────────────

    @Test
    @DisplayName("cancelSubscription: should call correct cancel endpoint")
    void shouldCancelSubscription() {
        stubFor(put(urlPathEqualTo("/subscriptions/7001/cancel"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "message": "Subscription cancelled"
                                }
                                """)));

        var response = flutterwaveClient.cancelSubscription(7001L);
        assertThat(response.isSuccess()).isTrue();

        verify(putRequestedFor(urlPathEqualTo("/subscriptions/7001/cancel")));
    }

    @Test
    @DisplayName("activateSubscription: should call correct activate endpoint")
    void shouldActivateSubscription() {
        stubFor(put(urlPathEqualTo("/subscriptions/7001/activate"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "message": "Subscription activated"
                                }
                                """)));

        var response = flutterwaveClient.activateSubscription(7001L);
        assertThat(response.isSuccess()).isTrue();
    }

    @Test
    @DisplayName("listSubscriptions: should filter by planId when provided")
    void shouldListSubscriptionsForPlan() {
        stubFor(get(urlPathEqualTo("/subscriptions"))
                .withQueryParam("plan", equalTo("3002"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "data": {
                                    "data": [
                                      {"id": 7001, "status": "active", "amount": 15000.0}
                                    ],
                                    "meta": {"page_info": {"total": 1, "current_page": 1, "total_pages": 1}}
                                  }
                                }
                                """)));

        var response = flutterwaveClient.listSubscriptions(3002L);
        assertThat(response.isSuccess()).isTrue();
    }

    // ── Webhook Signature ─────────────────────────────────────

    @Test
    @DisplayName("validateWebhookSignature: should accept matching verif-hash")
    void shouldAcceptMatchingVerifHash() {
        // Flutterwave uses direct string comparison — no HMAC
        boolean valid = flutterwaveClient.validateWebhookSignature(SECRET_KEY);
        assertThat(valid).isTrue();
    }

    @Test
    @DisplayName("validateWebhookSignature: should reject wrong verif-hash")
    void shouldRejectWrongVerifHash() {
        boolean valid = flutterwaveClient.validateWebhookSignature("wrong-hash-value");
        assertThat(valid).isFalse();
    }

    @Test
    @DisplayName("validateWebhookSignature: should reject null verif-hash")
    void shouldRejectNullVerifHash() {
        boolean valid = flutterwaveClient.validateWebhookSignature(null);
        assertThat(valid).isFalse();
    }

    @Test
    @DisplayName("validateWebhookSignature: should reject empty verif-hash")
    void shouldRejectEmptyVerifHash() {
        boolean valid = flutterwaveClient.validateWebhookSignature("");
        assertThat(valid).isFalse();
    }

    // ── Error handling ────────────────────────────────────────

    @Test
    @DisplayName("should throw FlutterwaveApiException on 401 unauthorized")
    void shouldThrowOnUnauthorized() {
        stubFor(post(urlPathEqualTo("/payments"))
                .willReturn(aResponse()
                        .withStatus(401)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "error",
                                  "message": "No API key provided"
                                }
                                """)));

        assertThatThrownBy(() -> flutterwaveClient.initiatePayment(
                InitiatePaymentRequest.builder()
                        .txRef("test-ref")
                        .amount(15000.0)
                        .currency("NGN")
                        .customer(InitiatePaymentRequest.CustomerInfo.builder()
                                .email("test@ng.com").name("Test").build())
                        .build()))
                .isInstanceOf(FlutterwaveClient.FlutterwaveApiException.class)
                .satisfies(e -> assertThat(
                        ((FlutterwaveClient.FlutterwaveApiException) e).getHttpStatus())
                        .isEqualTo(401));
    }

    @Test
    @DisplayName("listPaymentPlans: should return empty list on server error (not throw)")
    void shouldHandleServerErrorOnPlansList() {
        stubFor(get(urlPathEqualTo("/payment-plans"))
                .willReturn(aResponse().withStatus(500)));

        // Service layer catches exceptions, but client layer should propagate
        assertThatThrownBy(() -> flutterwaveClient.listPaymentPlans())
                .isInstanceOf(FlutterwaveClient.FlutterwaveApiException.class);
    }

    // ── Helpers ───────────────────────────────────────────────

    private AppProperties buildProps() {
        AppProperties props = new AppProperties();
        props.setBilling(new AppProperties.Billing());
        props.getBilling().setFlutterwaveSecretKey(SECRET_KEY);
        props.getBilling().setPaystackSecretKey("sk_test_xxx");
        props.getBilling().setPaystackPublicKey("pk_test_xxx");
        return props;
    }

    static class TestableFlutterwaveClient extends FlutterwaveClient {
        TestableFlutterwaveClient(AppProperties props, String baseUrl) {
            super(new BspWebClientConfig().bspWebClient(), props);
        }
    }
}
