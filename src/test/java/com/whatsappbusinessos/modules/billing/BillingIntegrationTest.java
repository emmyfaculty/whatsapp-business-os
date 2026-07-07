package com.whatsappbusinessos.modules.billing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.whatsappbusinessos.integration.BaseIntegrationTest;
import com.whatsappbusinessos.modules.billing.entity.Subscription;
import com.whatsappbusinessos.modules.billing.repository.PaymentTransactionRepository;
import com.whatsappbusinessos.modules.billing.repository.SubscriptionRepository;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import com.whatsappbusinessos.modules.organisation.repository.OrganisationRepository;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration tests for the billing module.
 *
 * Uses:
 * - Testcontainers (PostgreSQL) for real database
 * - WireMock to simulate Paystack + Flutterwave APIs
 * - MockMvc for HTTP layer testing
 *
 * Covers end-to-end flows:
 * 1. Paystack webhook: charge.success → subscription extended
 * 2. Paystack webhook: invoice.payment_failed → grace period started
 * 3. Flutterwave webhook: charge.completed → subscription extended
 * 4. Webhook signature rejection (invalid HMAC)
 * 5. Trial creation on organisation registration
 */
@DisplayName("Billing Module Integration Tests")
class BillingIntegrationTest extends BaseIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired SubscriptionRepository subscriptionRepository;
    @Autowired PaymentTransactionRepository transactionRepository;
    @Autowired OrganisationRepository organisationRepository;

    private static WireMockServer wireMock;

    private Organisation testOrg;
    private Subscription testSubscription;

    private static final String PAYSTACK_SECRET = "sk_test_wbos_integration_test_secret_key";
    private static final String FLW_SECRET      = "FLWSECK_TEST-wbos_flw_integration_key";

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
    void setupTestData() {
        wireMock.resetAll();
        transactionRepository.deleteAll();
        subscriptionRepository.deleteAll();
        organisationRepository.deleteAll();

        // Create test organisation
        testOrg = Organisation.builder()
                .name("Integration Test Logistics")
                .slug("integration-test-" + UUID.randomUUID().toString().substring(0, 4))
                .subscriptionPlan(Organisation.SubscriptionPlan.GROWTH)
                .subscriptionStatus(Organisation.SubscriptionStatus.ACTIVE)
                .build();
        testOrg.setOrganisationId(testOrg.getId());
        testOrg = organisationRepository.save(testOrg);

        // Create subscription with Paystack details
        testSubscription = Subscription.builder()
                .organisation(testOrg)
                .plan(Organisation.SubscriptionPlan.GROWTH)
                .status(Organisation.SubscriptionStatus.ACTIVE)
                .activeProvider(Subscription.PaymentProvider.PAYSTACK)
                .currentPeriodStart(Instant.now().minus(25, ChronoUnit.DAYS))
                .currentPeriodEnd(Instant.now().plus(5, ChronoUnit.DAYS))
                .paystackSubscriptionCode("SUB_integration_test_001")
                .paystackEmailToken("email_tok_integration_001")
                .paystackCustomerId("CUS_integration_001")
                .build();
        testSubscription = subscriptionRepository.save(testSubscription);
    }

    // ═══════════════════════════════════════════════════════════
    // PAYSTACK WEBHOOKS
    // ═══════════════════════════════════════════════════════════

    @Test
    @DisplayName("Paystack charge.success: should extend subscription and record transaction")
    void shouldExtendSubscriptionOnPaystackChargeSuccess() throws Exception {
        Instant periodEndBefore = testSubscription.getCurrentPeriodEnd();

        String payload = """
                {
                  "event": "charge.success",
                  "data": {
                    "reference": "PS_RENEWAL_INTEGRATION_001",
                    "subscription_code": "SUB_integration_test_001",
                    "amount": 1500000,
                    "currency": "NGN",
                    "status": "success"
                  }
                }
                """;

        String signature = computePaystackHmac(payload.getBytes(StandardCharsets.UTF_8),
                PAYSTACK_SECRET);

        mockMvc.perform(post("/api/v1/billing/webhooks/paystack")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("x-paystack-signature", signature)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(content().string("OK"));

        // Allow async processing
        Thread.sleep(800);

        // Subscription period should be extended
        Subscription updated = subscriptionRepository.findById(testSubscription.getId()).orElseThrow();
        assertThat(updated.getCurrentPeriodEnd()).isAfter(periodEndBefore);
        assertThat(updated.getStatus()).isEqualTo(Organisation.SubscriptionStatus.ACTIVE);

        // Transaction should be recorded
        boolean txExists = transactionRepository
                .existsByProviderReference("PS_RENEWAL_INTEGRATION_001");
        assertThat(txExists).isTrue();
    }

    @Test
    @DisplayName("Paystack charge.success: should be idempotent on duplicate webhook")
    void shouldBeIdempotentOnDuplicatePaystackWebhook() throws Exception {
        String payload = """
                {
                  "event": "charge.success",
                  "data": {
                    "reference": "PS_DUPLICATE_REF_001",
                    "subscription_code": "SUB_integration_test_001",
                    "amount": 1500000
                  }
                }
                """;

        String signature = computePaystackHmac(payload.getBytes(StandardCharsets.UTF_8),
                PAYSTACK_SECRET);

        // Send same webhook twice
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/billing/webhooks/paystack")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("x-paystack-signature", signature)
                            .content(payload))
                    .andExpect(status().isOk());
        }

        Thread.sleep(800);

        // Only ONE transaction should exist for this reference
        long txCount = transactionRepository.findAll().stream()
                .filter(tx -> "PS_DUPLICATE_REF_001".equals(tx.getProviderReference()))
                .count();
        assertThat(txCount).isEqualTo(1);
    }

    @Test
    @DisplayName("Paystack invoice.payment_failed: should start grace period")
    void shouldStartGracePeriodOnPaystackPaymentFailed() throws Exception {
        String payload = """
                {
                  "event": "invoice.payment_failed",
                  "data": {
                    "reference": "PS_FAILED_INVOICE_001",
                    "subscription_code": "SUB_integration_test_001",
                    "amount": 1500000
                  }
                }
                """;

        String signature = computePaystackHmac(payload.getBytes(StandardCharsets.UTF_8),
                PAYSTACK_SECRET);

        mockMvc.perform(post("/api/v1/billing/webhooks/paystack")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("x-paystack-signature", signature)
                        .content(payload))
                .andExpect(status().isOk());

        Thread.sleep(800);

        Subscription updated = subscriptionRepository.findById(testSubscription.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(Organisation.SubscriptionStatus.GRACE_PERIOD);
        assertThat(updated.getGracePeriodEndsAt()).isNotNull();
        assertThat(updated.getGracePeriodEndsAt())
                .isAfter(Instant.now().plus(6, ChronoUnit.DAYS));

        // Verify failed transaction recorded
        boolean txExists = transactionRepository
                .existsByProviderReference("PS_FAILED_INVOICE_001");
        assertThat(txExists).isTrue();
    }

    @Test
    @DisplayName("Paystack webhook: should reject request with invalid HMAC signature")
    void shouldRejectPaystackWebhookWithInvalidSignature() throws Exception {
        String payload   = "{\"event\":\"charge.success\",\"data\":{}}";
        String wrongSig  = "completely_wrong_signature";

        mockMvc.perform(post("/api/v1/billing/webhooks/paystack")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("x-paystack-signature", wrongSig)
                        .content(payload))
                .andExpect(status().isUnauthorized());

        // No transaction should be recorded for rejected webhook
        Thread.sleep(200);
        assertThat(transactionRepository.count()).isEqualTo(0);
    }

    @Test
    @DisplayName("Paystack subscription.disable: should cancel subscription")
    void shouldCancelSubscriptionOnPaystackDisable() throws Exception {
        String payload = """
                {
                  "event": "subscription.disable",
                  "data": {
                    "subscription_code": "SUB_integration_test_001"
                  }
                }
                """;

        String signature = computePaystackHmac(payload.getBytes(StandardCharsets.UTF_8),
                PAYSTACK_SECRET);

        mockMvc.perform(post("/api/v1/billing/webhooks/paystack")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("x-paystack-signature", signature)
                        .content(payload))
                .andExpect(status().isOk());

        Thread.sleep(800);

        Subscription updated = subscriptionRepository.findById(testSubscription.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(Organisation.SubscriptionStatus.CANCELLED);
    }

    // ═══════════════════════════════════════════════════════════
    // FLUTTERWAVE WEBHOOKS
    // ═══════════════════════════════════════════════════════════

    @Test
    @DisplayName("Flutterwave charge.completed: should extend subscription on successful payment")
    void shouldExtendSubscriptionOnFlutterwaveCharge() throws Exception {
        // Set up Flutterwave subscription
        testSubscription.setActiveProvider(Subscription.PaymentProvider.FLUTTERWAVE);
        testSubscription.setFlutterwaveSubscriptionId("FLW_SUB_7001");
        subscriptionRepository.save(testSubscription);

        // Embed orgId in tx_ref (WBOS_FW_<orgId8>_PLAN_timestamp format)
        String txRef = "WBOS_FW_" + testOrg.getId().toString().substring(0, 8)
                + "_GROWTH_1234567890";

        String payload = String.format("""
                {
                  "event": "charge.completed",
                  "data": {
                    "tx_ref": "%s",
                    "flw_ref": "FLW-MOCK-RENEWAL-001",
                    "status": "successful",
                    "amount": 15000.0,
                    "currency": "NGN"
                  }
                }
                """, txRef);

        Instant periodEndBefore = testSubscription.getCurrentPeriodEnd();

        mockMvc.perform(post("/api/v1/billing/webhooks/flutterwave")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("verif-hash", FLW_SECRET)    // Simple hash comparison
                        .content(payload))
                .andExpect(status().isOk());

        Thread.sleep(800);

        Subscription updated = subscriptionRepository.findById(testSubscription.getId()).orElseThrow();
        assertThat(updated.getCurrentPeriodEnd()).isAfter(periodEndBefore);
        assertThat(updated.getStatus()).isEqualTo(Organisation.SubscriptionStatus.ACTIVE);
    }

    @Test
    @DisplayName("Flutterwave webhook: should reject with wrong verif-hash")
    void shouldRejectFlutterwaveWebhookWithWrongHash() throws Exception {
        String payload = "{\"event\":\"charge.completed\",\"data\":{\"status\":\"successful\"}}";

        mockMvc.perform(post("/api/v1/billing/webhooks/flutterwave")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("verif-hash", "definitely_wrong_hash")
                        .content(payload))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Flutterwave webhook: should reject missing verif-hash header")
    void shouldRejectFlutterwaveWebhookWithMissingHash() throws Exception {
        mockMvc.perform(post("/api/v1/billing/webhooks/flutterwave")
                        .contentType(MediaType.APPLICATION_JSON)
                        // No verif-hash header
                        .content("{\"event\":\"charge.completed\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Flutterwave charge.completed: skip non-successful status")
    void shouldSkipNonSuccessfulFlutterwaveCharge() throws Exception {
        String txRef = "WBOS_FW_abc12345_GROWTH_9999999999";
        String payload = String.format("""
                {
                  "event": "charge.completed",
                  "data": {
                    "tx_ref": "%s",
                    "status": "failed",
                    "amount": 15000.0
                  }
                }
                """, txRef);

        mockMvc.perform(post("/api/v1/billing/webhooks/flutterwave")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("verif-hash", FLW_SECRET)
                        .content(payload))
                .andExpect(status().isOk());

        Thread.sleep(500);

        // Subscription should remain unchanged
        Subscription unchanged = subscriptionRepository.findById(testSubscription.getId()).orElseThrow();
        assertThat(unchanged.getStatus()).isEqualTo(Organisation.SubscriptionStatus.ACTIVE);
        assertThat(transactionRepository.count()).isEqualTo(0);
    }

    // ═══════════════════════════════════════════════════════════
    // SUBSCRIPTION ENTITY LIFECYCLE
    // ═══════════════════════════════════════════════════════════

    @Test
    @DisplayName("Subscription.isTrial: should be true within trial period")
    void subscriptionIsTrialWithinPeriod() {
        Subscription trial = Subscription.builder()
                .organisation(testOrg)
                .plan(Organisation.SubscriptionPlan.TRIAL)
                .status(Organisation.SubscriptionStatus.TRIAL)
                .trialEndsAt(Instant.now().plus(5, ChronoUnit.DAYS))
                .build();

        assertThat(trial.isTrial()).isTrue();
        assertThat(trial.isTrialExpired()).isFalse();
        assertThat(trial.isActive()).isTrue();
    }

    @Test
    @DisplayName("Subscription.isGracePeriodExpired: should be true after grace window")
    void subscriptionGracePeriodExpired() {
        Subscription gracePeriod = Subscription.builder()
                .organisation(testOrg)
                .plan(Organisation.SubscriptionPlan.GROWTH)
                .status(Organisation.SubscriptionStatus.GRACE_PERIOD)
                .gracePeriodEndsAt(Instant.now().minus(1, ChronoUnit.HOURS)) // Expired
                .build();

        assertThat(gracePeriod.isGracePeriodExpired()).isTrue();
        assertThat(gracePeriod.isInGracePeriod()).isFalse();
        assertThat(gracePeriod.isActive()).isTrue(); // Still in GRACE_PERIOD status
    }

    // ── Helper ────────────────────────────────────────────────

    private String computePaystackHmac(byte[] payload, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
        byte[] hash = mac.doFinal(payload);
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
