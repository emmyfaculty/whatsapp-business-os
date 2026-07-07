package com.whatsappbusinessos.modules.billing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveClient;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackClient;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackModels.PaystackWebhookEvent;
import com.whatsappbusinessos.modules.billing.service.BillingService;
import com.whatsappbusinessos.modules.billing.service.BillingWebhookService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for BillingWebhookService.
 *
 * Tests:
 * - Paystack HMAC-SHA512 signature gate (accept / reject)
 * - Flutterwave verif-hash gate (accept / reject)
 * - Event dispatch to BillingService
 * - Async processing isolation (failures don't block the HTTP thread)
 */
@DisplayName("BillingWebhookService Unit Tests")
@ExtendWith(MockitoExtension.class)
class BillingWebhookServiceTest {

    @Mock PaystackClient paystackClient;
    @Mock FlutterwaveClient flutterwaveClient;
    @Mock BillingService billingService;

    @InjectMocks BillingWebhookService webhookService;

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        // Inject ObjectMapper via reflection since @InjectMocks won't find it
        org.springframework.test.util.ReflectionTestUtils.setField(
                webhookService, "objectMapper", objectMapper);
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("Paystack webhook processing")
    class PaystackWebhookTests {

        @Test
        @DisplayName("should accept webhook with valid signature and return true")
        void shouldAcceptValidSignature() {
            byte[] rawBody    = "{\"event\":\"charge.success\"}".getBytes(StandardCharsets.UTF_8);
            String validSig   = "valid_signature";

            when(paystackClient.validateWebhookSignature(rawBody, validSig)).thenReturn(true);

            boolean result = webhookService.processPaystackWebhook(
                    rawBody, validSig, "{\"event\":\"charge.success\"}");

            assertThat(result).isTrue();
            verify(paystackClient).validateWebhookSignature(rawBody, validSig);
        }

        @Test
        @DisplayName("should reject webhook with invalid signature and return false")
        void shouldRejectInvalidSignature() {
            byte[] rawBody   = "{}".getBytes();
            String wrongSig  = "invalid_signature";

            when(paystackClient.validateWebhookSignature(rawBody, wrongSig)).thenReturn(false);

            boolean result = webhookService.processPaystackWebhook(rawBody, wrongSig, "{}");

            assertThat(result).isFalse();
            // BillingService should NOT be called with invalid signature
            verify(billingService, never()).handlePaystackEvent(any(), any());
        }

        @Test
        @DisplayName("should reject webhook with null signature")
        void shouldRejectNullSignature() {
            byte[] rawBody = "{}".getBytes();
            when(paystackClient.validateWebhookSignature(rawBody, null)).thenReturn(false);

            boolean result = webhookService.processPaystackWebhook(rawBody, null, "{}");

            assertThat(result).isFalse();
        }

        @Test
        @DisplayName("should dispatch parsed event to BillingService asynchronously")
        void shouldDispatchEventToBillingService() throws Exception {
            String payload  = "{\"event\":\"charge.success\",\"data\":{\"reference\":\"REF001\"}}";
            byte[] rawBody  = payload.getBytes(StandardCharsets.UTF_8);

            when(paystackClient.validateWebhookSignature(rawBody, "valid_sig"))
                    .thenReturn(true);

            webhookService.processPaystackWebhook(rawBody, "valid_sig", payload);

            // Give @Async a moment to run (or call the sync method directly in tests)
            webhookService.processPaystackAsync(payload);

            verify(billingService).handlePaystackEvent(
                    argThat(event ->
                            PaystackWebhookEvent.CHARGE_SUCCESS.equals(event.getEvent())
                            && "REF001".equals(event.getReference())),
                    eq(payload));
        }

        @Test
        @DisplayName("should handle malformed JSON gracefully — not throw to HTTP layer")
        void shouldHandleMalformedJsonGracefully() {
            String badJson = "{not valid json!!!";

            // Should not throw — bad events are logged and swallowed
            webhookService.processPaystackAsync(badJson);

            verify(billingService, never()).handlePaystackEvent(any(), any());
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("Flutterwave webhook processing")
    class FlutterwaveWebhookTests {

        @Test
        @DisplayName("should accept webhook with valid verif-hash and return true")
        void shouldAcceptValidVerifHash() {
            String payload   = "{\"event\":\"charge.completed\"}";
            String validHash = "correct_verif_hash";

            when(flutterwaveClient.validateWebhookSignature(validHash)).thenReturn(true);

            boolean result = webhookService.processFlutterwaveWebhook(validHash, payload);

            assertThat(result).isTrue();
        }

        @Test
        @DisplayName("should reject webhook with wrong verif-hash and return false")
        void shouldRejectWrongVerifHash() {
            when(flutterwaveClient.validateWebhookSignature("wrong_hash")).thenReturn(false);

            boolean result = webhookService.processFlutterwaveWebhook(
                    "wrong_hash", "{\"event\":\"charge.completed\"}");

            assertThat(result).isFalse();
            verify(billingService, never()).handleFlutterwaveEvent(any(), any());
        }

        @Test
        @DisplayName("should dispatch parsed Flutterwave event to BillingService")
        void shouldDispatchFlutterwaveEvent() {
            String payload = "{\"event\":\"charge.completed\",\"data\":{\"tx_ref\":\"FW_REF_001\"}}";

            webhookService.processFlutterwaveAsync(payload);

            verify(billingService).handleFlutterwaveEvent(
                    argThat(event -> "charge.completed".equals(event.getEvent())),
                    eq(payload));
        }

        @Test
        @DisplayName("should handle unknown event types gracefully")
        void shouldHandleUnknownEventTypes() {
            String payload = "{\"event\":\"unknown.event.type\",\"data\":{}}";

            // Should not throw
            webhookService.processFlutterwaveAsync(payload);

            // handleFlutterwaveEvent is called — it handles unknown events via its switch default
            verify(billingService).handleFlutterwaveEvent(
                    argThat(event -> "unknown.event.type".equals(event.getEvent())),
                    eq(payload));
        }

        @Test
        @DisplayName("should handle BillingService exception gracefully")
        void shouldHandleBillingServiceException() {
            String payload = "{\"event\":\"charge.completed\",\"data\":{}}";

            doThrow(new RuntimeException("Database error"))
                    .when(billingService).handleFlutterwaveEvent(any(), any());

            // Should NOT propagate the exception — async layer absorbs it
            webhookService.processFlutterwaveAsync(payload);

            // No exception thrown to the caller
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("Edge cases")
    class EdgeCaseTests {

        @Test
        @DisplayName("Paystack: should use raw bytes for signature (not string conversion)")
        void shouldUseRawBytesForPaystackSignature() {
            // Raw bytes and string bytes may differ for non-ASCII content
            byte[] rawBody   = new byte[]{(byte) 0xC2, (byte) 0xA3, 0x7B, 0x7D}; // Non-ASCII
            String signature = "some_sig";

            when(paystackClient.validateWebhookSignature(rawBody, signature)).thenReturn(true);

            boolean result = webhookService.processPaystackWebhook(rawBody, signature, "{}");

            assertThat(result).isTrue();
            // Verify raw bytes (not string converted) were passed to validation
            verify(paystackClient).validateWebhookSignature(eq(rawBody), eq(signature));
        }

        @Test
        @DisplayName("Paystack: empty payload body should still be validated")
        void shouldValidateEmptyPaystackPayload() {
            byte[] emptyBody = new byte[0];
            when(paystackClient.validateWebhookSignature(emptyBody, "sig")).thenReturn(true);

            boolean result = webhookService.processPaystackWebhook(emptyBody, "sig", "");
            assertThat(result).isTrue();
        }
    }
}
