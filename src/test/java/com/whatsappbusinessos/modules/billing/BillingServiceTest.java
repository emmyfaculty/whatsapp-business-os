package com.whatsappbusinessos.modules.billing;

import com.whatsappbusinessos.common.exception.WbosExceptions.*;
import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveClient;
import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveModels.*;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackClient;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackModels.*;
import com.whatsappbusinessos.modules.billing.dto.BillingDtos.*;
import com.whatsappbusinessos.modules.billing.entity.PaymentTransaction;
import com.whatsappbusinessos.modules.billing.entity.Subscription;
import com.whatsappbusinessos.modules.billing.repository.PaymentTransactionRepository;
import com.whatsappbusinessos.modules.billing.repository.SubscriptionRepository;
import com.whatsappbusinessos.modules.billing.service.BillingService;
import com.whatsappbusinessos.modules.billing.service.PlanCatalog;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import com.whatsappbusinessos.modules.organisation.repository.OrganisationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for BillingService.
 *
 * All external dependencies (Paystack, Flutterwave, DB) are mocked.
 * Tests focus on business logic: lifecycle transitions, idempotency,
 * event handling, and error conditions.
 */
@DisplayName("BillingService Unit Tests")
@ExtendWith(MockitoExtension.class)
class BillingServiceTest {

    @Mock SubscriptionRepository subscriptionRepository;
    @Mock PaymentTransactionRepository transactionRepository;
    @Mock OrganisationRepository organisationRepository;
    @Mock PaystackClient paystackClient;
    @Mock FlutterwaveClient flutterwaveClient;
    @Mock PlanCatalog planCatalog;

    @InjectMocks BillingService billingService;

    private UUID orgId;
    private Organisation organisation;
    private Subscription activeSubscription;
    private Subscription trialSubscription;

    @BeforeEach
    void setUp() {
        orgId = UUID.randomUUID();

        // Set @Value fields via ReflectionTestUtils
        ReflectionTestUtils.setField(billingService, "gracePeriodDays", 7);
        ReflectionTestUtils.setField(billingService, "trialPeriodDays", 14);
        ReflectionTestUtils.setField(billingService, "callbackBaseUrl",
                "https://app.whatsappbusinessos.com");

        organisation = Organisation.builder()
                .name("SwiftExpress Logistics Ltd")
                .slug("swiftexpress")
                .subscriptionPlan(Organisation.SubscriptionPlan.GROWTH)
                .subscriptionStatus(Organisation.SubscriptionStatus.ACTIVE)
                .build();
        organisation.setOrganisationId(orgId);

        activeSubscription = Subscription.builder()
                .organisation(organisation)
                .plan(Organisation.SubscriptionPlan.GROWTH)
                .status(Organisation.SubscriptionStatus.ACTIVE)
                .activeProvider(Subscription.PaymentProvider.PAYSTACK)
                .currentPeriodStart(Instant.now().minus(5, ChronoUnit.DAYS))
                .currentPeriodEnd(Instant.now().plus(25, ChronoUnit.DAYS))
                .paystackSubscriptionCode("SUB_test001")
                .paystackEmailToken("email_token_xyz")
                .paystackCustomerId("CUS_test001")
                .build();

        trialSubscription = Subscription.builder()
                .organisation(organisation)
                .plan(Organisation.SubscriptionPlan.TRIAL)
                .status(Organisation.SubscriptionStatus.TRIAL)
                .trialEndsAt(Instant.now().plus(10, ChronoUnit.DAYS))
                .build();
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("createTrialSubscription()")
    class CreateTrialTests {

        @Test
        @DisplayName("should create 14-day trial and sync to organisation")
        void shouldCreateTrialSubscription() {
            when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(organisationRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            Subscription result = billingService.createTrialSubscription(organisation);

            assertThat(result.getPlan()).isEqualTo(Organisation.SubscriptionPlan.TRIAL);
            assertThat(result.getStatus()).isEqualTo(Organisation.SubscriptionStatus.TRIAL);
            assertThat(result.getTrialEndsAt()).isAfter(Instant.now().plus(13, ChronoUnit.DAYS));
            assertThat(result.getTrialEndsAt()).isBefore(Instant.now().plus(15, ChronoUnit.DAYS));

            // Verify organisation status synced
            verify(organisationRepository).save(argThat(org ->
                    org.getSubscriptionPlan() == Organisation.SubscriptionPlan.TRIAL
                    && org.getSubscriptionStatus() == Organisation.SubscriptionStatus.TRIAL));
        }

        @Test
        @DisplayName("should set trialEndsAt exactly trialPeriodDays from now")
        void shouldSetCorrectTrialEndDate() {
            when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(organisationRepository.save(any())).thenReturn(organisation);

            Subscription result = billingService.createTrialSubscription(organisation);

            Instant expectedEnd = Instant.now().plus(14, ChronoUnit.DAYS);
            // Allow 5-second tolerance for test execution time
            assertThat(result.getTrialEndsAt())
                    .isAfter(expectedEnd.minus(5, ChronoUnit.SECONDS))
                    .isBefore(expectedEnd.plus(5, ChronoUnit.SECONDS));
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("initiateCheckout()")
    class InitiateCheckoutTests {

        @BeforeEach
        void setUp() {
            when(subscriptionRepository.findByOrganisationId(orgId))
                    .thenReturn(Optional.of(activeSubscription));
            when(organisationRepository.findById(orgId))
                    .thenReturn(Optional.of(organisation));
        }

        @Test
        @DisplayName("Paystack: should return authorization URL and reference")
        void shouldInitiatePaystackCheckout() {
            when(planCatalog.getPaystackCode(Organisation.SubscriptionPlan.GROWTH))
                    .thenReturn("PLN_growth_001");

            var initData = new InitialiseTransactionData();
            initData.setAuthorizationUrl("https://checkout.paystack.com/test-access");
            initData.setAccessCode("access_test_001");
            initData.setReference("WBOS_PS_ref001");

            var paystackResp = new PaystackResponse<InitialiseTransactionData>();
            paystackResp.setStatus(true);
            paystackResp.setData(initData);

            when(paystackClient.initialiseTransaction(any())).thenReturn(paystackResp);
            // Mock customer fetch/create
            when(paystackClient.fetchCustomer(any()))
                    .thenThrow(new RuntimeException("not found"));
            var custData = new PaystackCustomerData();
            custData.setCustomerCode("CUS_new001");
            var custResp = new PaystackResponse<PaystackCustomerData>();
            custResp.setStatus(true);
            custResp.setData(custData);
            when(paystackClient.createCustomer(any())).thenReturn(custResp);
            when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            var request = new InitiateSubscriptionRequest();
            request.setPlan(Organisation.SubscriptionPlan.GROWTH);
            request.setProvider(Subscription.PaymentProvider.PAYSTACK);

            CheckoutResponse response = billingService.initiateCheckout(orgId, request);

            assertThat(response).isNotNull();
            assertThat(response.getPaymentUrl())
                    .isEqualTo("https://checkout.paystack.com/test-access");
            assertThat(response.getProvider()).isEqualTo(Subscription.PaymentProvider.PAYSTACK);
            assertThat(response.getReference()).isNotBlank();
            assertThat(response.getAccessCode()).isEqualTo("access_test_001");
        }

        @Test
        @DisplayName("Flutterwave: should return checkout link and tx_ref")
        void shouldInitiateFlutterwaveCheckout() {
            when(planCatalog.getFlutterwavePlanId(Organisation.SubscriptionPlan.GROWTH))
                    .thenReturn("3002");

            var initData = new InitiatePaymentData();
            initData.setLink("https://checkout.flutterwave.com/v3/hosted/pay/flw-test");

            var flwResp = new FlwResponse<InitiatePaymentData>();
            flwResp.setStatus("success");
            flwResp.setData(initData);

            when(flutterwaveClient.initiatePayment(any())).thenReturn(flwResp);

            var request = new InitiateSubscriptionRequest();
            request.setPlan(Organisation.SubscriptionPlan.GROWTH);
            request.setProvider(Subscription.PaymentProvider.FLUTTERWAVE);

            CheckoutResponse response = billingService.initiateCheckout(orgId, request);

            assertThat(response.getPaymentUrl())
                    .isEqualTo("https://checkout.flutterwave.com/v3/hosted/pay/flw-test");
            assertThat(response.getProvider()).isEqualTo(Subscription.PaymentProvider.FLUTTERWAVE);
            assertThat(response.getReference()).contains("FW");
        }

        @Test
        @DisplayName("should reject TRIAL plan checkout")
        void shouldRejectTrialPlanCheckout() {
            var request = new InitiateSubscriptionRequest();
            request.setPlan(Organisation.SubscriptionPlan.TRIAL);
            request.setProvider(Subscription.PaymentProvider.PAYSTACK);

            assertThatThrownBy(() -> billingService.initiateCheckout(orgId, request))
                    .isInstanceOf(InvalidRequestException.class)
                    .hasMessageContaining("TRIAL");
        }

        @Test
        @DisplayName("should reject ENTERPRISE plan checkout (contact sales)")
        void shouldRejectEnterprisePlanCheckout() {
            var request = new InitiateSubscriptionRequest();
            request.setPlan(Organisation.SubscriptionPlan.ENTERPRISE);
            request.setProvider(Subscription.PaymentProvider.PAYSTACK);

            assertThatThrownBy(() -> billingService.initiateCheckout(orgId, request))
                    .isInstanceOf(InvalidRequestException.class)
                    .hasMessageContaining("Enterprise");
        }

        @Test
        @DisplayName("should throw when Paystack plan code not initialised")
        void shouldThrowWhenPaystackPlanNotInitialised() {
            when(planCatalog.getPaystackCode(Organisation.SubscriptionPlan.GROWTH))
                    .thenReturn(null); // Plan not synced yet

            // Fresh customer (not found → create)
            when(paystackClient.fetchCustomer(any()))
                    .thenThrow(new RuntimeException("not found"));
            var custData = new PaystackCustomerData();
            custData.setCustomerCode("CUS_xxx");
            var custResp = new PaystackResponse<PaystackCustomerData>();
            custResp.setStatus(true);
            custResp.setData(custData);
            when(paystackClient.createCustomer(any())).thenReturn(custResp);
            when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            var request = new InitiateSubscriptionRequest();
            request.setPlan(Organisation.SubscriptionPlan.GROWTH);
            request.setProvider(Subscription.PaymentProvider.PAYSTACK);

            assertThatThrownBy(() -> billingService.initiateCheckout(orgId, request))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessageContaining("plan not initialised");
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("verifyAndActivate()")
    class VerifyAndActivateTests {

        @Test
        @DisplayName("Paystack: should activate subscription on successful payment")
        void shouldActivateOnPaystackSuccess() {
            when(transactionRepository.existsByProviderReference("PS_REF_001"))
                    .thenReturn(false);
            when(subscriptionRepository.findByOrganisationId(orgId))
                    .thenReturn(Optional.of(trialSubscription));

            // Build verify response
            var auth = new PaystackAuthorizationData();
            auth.setAuthorizationCode("AUTH_xyz");

            var customer = new PaystackCustomerData();
            customer.setCustomerCode("CUS_test001");

            var subscription = new PaystackSubscriptionData();
            subscription.setSubscriptionCode("SUB_new001");
            subscription.setEmailToken("email_tok_001");

            var txData = new VerifyTransactionData();
            txData.setReference("PS_REF_001");
            txData.setStatus("success");
            txData.setAmount(1_500_000L);
            txData.setCurrency("NGN");
            txData.setAuthorization(auth);
            txData.setCustomer(customer);
            txData.setSubscription(subscription);
            txData.setMetadata(Map.of("plan", "GROWTH"));

            var verifyResp = new PaystackResponse<VerifyTransactionData>();
            verifyResp.setStatus(true);
            verifyResp.setData(txData);

            when(paystackClient.verifyTransaction("PS_REF_001")).thenReturn(verifyResp);
            when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(organisationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(transactionRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            var request = new VerifyPaymentRequest();
            request.setReference("PS_REF_001");
            request.setProvider(Subscription.PaymentProvider.PAYSTACK);

            SubscriptionResponse response = billingService.verifyAndActivate(orgId, request);

            assertThat(response.getStatus()).isEqualTo(Organisation.SubscriptionStatus.ACTIVE);
            assertThat(response.getPlan()).isEqualTo(Organisation.SubscriptionPlan.GROWTH);
            assertThat(response.isActive()).isTrue();

            verify(transactionRepository).save(argThat(tx ->
                    tx.getStatus() == PaymentTransaction.TransactionStatus.SUCCESS
                    && tx.getProvider() == Subscription.PaymentProvider.PAYSTACK
                    && tx.getAmountNgn().compareTo(new BigDecimal("15000.00")) == 0));
        }

        @Test
        @DisplayName("Paystack: should record failed transaction and throw on non-success status")
        void shouldThrowAndRecordOnPaystackFailure() {
            when(transactionRepository.existsByProviderReference("PS_FAIL_REF"))
                    .thenReturn(false);
            when(subscriptionRepository.findByOrganisationId(orgId))
                    .thenReturn(Optional.of(activeSubscription));

            var txData = new VerifyTransactionData();
            txData.setReference("PS_FAIL_REF");
            txData.setStatus("failed");
            txData.setAmount(1_500_000L);

            var verifyResp = new PaystackResponse<VerifyTransactionData>();
            verifyResp.setStatus(true);
            verifyResp.setData(txData);

            when(paystackClient.verifyTransaction("PS_FAIL_REF")).thenReturn(verifyResp);
            when(transactionRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            var request = new VerifyPaymentRequest();
            request.setReference("PS_FAIL_REF");
            request.setProvider(Subscription.PaymentProvider.PAYSTACK);

            assertThatThrownBy(() -> billingService.verifyAndActivate(orgId, request))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessageContaining("not successful");

            // Failed transaction should still be recorded
            verify(transactionRepository).save(argThat(tx ->
                    tx.getStatus() == PaymentTransaction.TransactionStatus.FAILED));
        }

        @Test
        @DisplayName("should be idempotent — skip processing for already-processed reference")
        void shouldBeIdempotent() {
            when(transactionRepository.existsByProviderReference("ALREADY_PROCESSED"))
                    .thenReturn(true);
            when(subscriptionRepository.findByOrganisationId(orgId))
                    .thenReturn(Optional.of(activeSubscription));

            var request = new VerifyPaymentRequest();
            request.setReference("ALREADY_PROCESSED");
            request.setProvider(Subscription.PaymentProvider.PAYSTACK);

            SubscriptionResponse response = billingService.verifyAndActivate(orgId, request);

            // Should return current subscription without calling Paystack
            verify(paystackClient, never()).verifyTransaction(any());
            assertThat(response).isNotNull();
        }

        @Test
        @DisplayName("Flutterwave: should activate on successful payment")
        void shouldActivateOnFlutterwaveSuccess() {
            when(transactionRepository.existsByProviderReference("FW_TX_REF_001"))
                    .thenReturn(false);
            when(subscriptionRepository.findByOrganisationId(orgId))
                    .thenReturn(Optional.of(trialSubscription));

            var txData = new VerifyTransactionData();
            txData.setTxRef("FW_TX_REF_001");
            txData.setFlwRef("FLW-MOCK-001");
            txData.setStatus("successful");
            txData.setAmount(15000.0);
            txData.setCurrency("NGN");
            txData.setId(789012L);

            var flwCustomer = new FlwCustomerData();
            flwCustomer.setId(5001L);
            flwCustomer.setEmail("owner@logistics.ng");
            txData.setCustomer(flwCustomer);

            var flwResp = new FlwResponse<java.util.List<VerifyTransactionData>>();
            flwResp.setStatus("success");
            flwResp.setData(List.of(txData));

            when(flutterwaveClient.verifyByTxRef("FW_TX_REF_001")).thenReturn(flwResp);
            when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(organisationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(transactionRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            var request = new VerifyPaymentRequest();
            request.setReference("FW_TX_REF_001");
            request.setProvider(Subscription.PaymentProvider.FLUTTERWAVE);

            SubscriptionResponse response = billingService.verifyAndActivate(orgId, request);

            assertThat(response.getStatus()).isEqualTo(Organisation.SubscriptionStatus.ACTIVE);
            assertThat(response.getActiveProvider())
                    .isEqualTo(Subscription.PaymentProvider.FLUTTERWAVE);

            verify(transactionRepository).save(argThat(tx ->
                    tx.getStatus() == PaymentTransaction.TransactionStatus.SUCCESS
                    && tx.getProvider() == Subscription.PaymentProvider.FLUTTERWAVE));
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("handlePaystackEvent() — webhook processing")
    class PaystackWebhookTests {

        @Test
        @DisplayName("charge.success: should extend billing period by 30 days")
        void shouldExtendPeriodOnChargeSuccess() {
            Instant originalEnd = Instant.now().plus(2, ChronoUnit.DAYS);
            activeSubscription.setCurrentPeriodEnd(originalEnd);

            when(subscriptionRepository.findByPaystackSubscriptionCode("SUB_test001"))
                    .thenReturn(Optional.of(activeSubscription));
            when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(organisationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(transactionRepository.existsByProviderReference("PS_RENEWAL_REF"))
                    .thenReturn(false);
            when(transactionRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            var event = new PaystackWebhookEvent();
            event.setEvent(PaystackWebhookEvent.CHARGE_SUCCESS);
            event.setData(Map.of(
                    "reference", "PS_RENEWAL_REF",
                    "subscription_code", "SUB_test001",
                    "amount", 1_500_000L));

            billingService.handlePaystackEvent(event, "{\"event\":\"charge.success\"}");

            verify(subscriptionRepository).save(argThat(sub -> {
                // Period should be extended (currentPeriodEnd > original)
                return sub.getCurrentPeriodEnd().isAfter(originalEnd);
            }));
        }

        @Test
        @DisplayName("charge.success: should be idempotent on duplicate webhook")
        void shouldBeIdempotentOnDuplicateChargeSuccess() {
            when(subscriptionRepository.findByPaystackSubscriptionCode("SUB_test001"))
                    .thenReturn(Optional.of(activeSubscription));
            when(transactionRepository.existsByProviderReference("ALREADY_DONE"))
                    .thenReturn(true); // Already processed

            var event = new PaystackWebhookEvent();
            event.setEvent(PaystackWebhookEvent.CHARGE_SUCCESS);
            event.setData(Map.of(
                    "reference", "ALREADY_DONE",
                    "subscription_code", "SUB_test001",
                    "amount", 1_500_000L));

            billingService.handlePaystackEvent(event, "{}");

            // Should NOT save subscription again
            verify(subscriptionRepository, never()).save(any());
        }

        @Test
        @DisplayName("invoice.payment_failed: should start 7-day grace period")
        void shouldStartGracePeriodOnPaymentFailed() {
            when(subscriptionRepository.findByPaystackSubscriptionCode("SUB_test001"))
                    .thenReturn(Optional.of(activeSubscription));
            when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(organisationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(transactionRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            var event = new PaystackWebhookEvent();
            event.setEvent(PaystackWebhookEvent.INVOICE_PAYMENT_FAILED);
            event.setData(Map.of(
                    "reference", "FAILED_INVOICE_REF",
                    "subscription_code", "SUB_test001",
                    "amount", 1_500_000L));

            billingService.handlePaystackEvent(event, "{}");

            verify(subscriptionRepository).save(argThat(sub ->
                    sub.getStatus() == Organisation.SubscriptionStatus.GRACE_PERIOD
                    && sub.getGracePeriodEndsAt() != null
                    && sub.getGracePeriodEndsAt().isAfter(Instant.now().plus(6, ChronoUnit.DAYS))));

            verify(transactionRepository).save(argThat(tx ->
                    tx.getStatus() == PaymentTransaction.TransactionStatus.FAILED));
        }

        @Test
        @DisplayName("subscription.disable: should mark subscription CANCELLED")
        void shouldCancelOnSubscriptionDisable() {
            when(subscriptionRepository.findByPaystackSubscriptionCode("SUB_test001"))
                    .thenReturn(Optional.of(activeSubscription));
            when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(organisationRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            var event = new PaystackWebhookEvent();
            event.setEvent(PaystackWebhookEvent.SUBSCRIPTION_DISABLE);
            event.setData(Map.of("subscription_code", "SUB_test001"));

            billingService.handlePaystackEvent(event, "{}");

            verify(subscriptionRepository).save(argThat(sub ->
                    sub.getStatus() == Organisation.SubscriptionStatus.CANCELLED));
        }

        @Test
        @DisplayName("refund: should record refund transaction")
        void shouldRecordRefund() {
            var originalTx = PaymentTransaction.builder()
                    .organisationId(orgId)
                    .provider(Subscription.PaymentProvider.PAYSTACK)
                    .providerReference("PS_ORIGINAL_REF")
                    .amountKobo(1_500_000L)
                    .amountNgn(new BigDecimal("15000.00"))
                    .plan(Organisation.SubscriptionPlan.GROWTH)
                    .build();

            when(transactionRepository.findByProviderReference("PS_ORIGINAL_REF"))
                    .thenReturn(Optional.of(originalTx));
            when(transactionRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            var event = new PaystackWebhookEvent();
            event.setEvent(PaystackWebhookEvent.REFUND);
            event.setData(Map.of("reference", "PS_ORIGINAL_REF"));

            billingService.handlePaystackEvent(event, "{}");

            verify(transactionRepository).save(argThat(tx ->
                    tx.getType() == PaymentTransaction.TransactionType.REFUND
                    && tx.getStatus() == PaymentTransaction.TransactionStatus.REVERSED
                    && tx.getAmountKobo().equals(1_500_000L)));
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("cancelSubscription()")
    class CancelSubscriptionTests {

        @Test
        @DisplayName("should disable at Paystack and mark CANCELLED")
        void shouldCancelPaystackSubscription() {
            when(subscriptionRepository.findByOrganisationId(orgId))
                    .thenReturn(Optional.of(activeSubscription));

            var disableResp = new PaystackResponse<String>();
            disableResp.setStatus(true);
            when(paystackClient.disableSubscription("SUB_test001", "email_token_xyz"))
                    .thenReturn(disableResp);
            when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(organisationRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            var request = new CancelSubscriptionRequest();
            request.setReason("Too expensive");

            SubscriptionResponse response = billingService.cancelSubscription(orgId, request);

            assertThat(response.getStatus()).isEqualTo(Organisation.SubscriptionStatus.CANCELLED);
            verify(paystackClient).disableSubscription("SUB_test001", "email_token_xyz");
        }

        @Test
        @DisplayName("should still cancel if provider disable call fails")
        void shouldCancelEvenIfProviderCallFails() {
            when(subscriptionRepository.findByOrganisationId(orgId))
                    .thenReturn(Optional.of(activeSubscription));
            when(paystackClient.disableSubscription(any(), any()))
                    .thenThrow(new RuntimeException("Provider unavailable"));
            when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(organisationRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            var request = new CancelSubscriptionRequest();

            // Should NOT throw — provider failure is logged and ignored
            SubscriptionResponse response = billingService.cancelSubscription(orgId, request);

            assertThat(response.getStatus()).isEqualTo(Organisation.SubscriptionStatus.CANCELLED);
            verify(subscriptionRepository).save(argThat(sub ->
                    sub.getStatus() == Organisation.SubscriptionStatus.CANCELLED));
        }

        @Test
        @DisplayName("should throw if subscription is already cancelled")
        void shouldThrowIfAlreadyCancelled() {
            activeSubscription.setStatus(Organisation.SubscriptionStatus.CANCELLED);
            when(subscriptionRepository.findByOrganisationId(orgId))
                    .thenReturn(Optional.of(activeSubscription));

            var request = new CancelSubscriptionRequest();

            assertThatThrownBy(() -> billingService.cancelSubscription(orgId, request))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessageContaining("already cancelled");
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("handleFlutterwaveEvent() — webhook processing")
    class FlutterwaveWebhookTests {

        @Test
        @DisplayName("charge.completed: should extend billing period")
        void shouldExtendPeriodOnChargeCompleted() {
            // Reference contains orgId: WBOS_FW_<orgId8>_GROWTH_timestamp
            String txRef = "WBOS_FW_" + orgId.toString().substring(0, 8)
                    + "_GROWTH_1234567890";

            when(subscriptionRepository.findByOrganisationId(any()))
                    .thenReturn(Optional.of(activeSubscription));
            when(transactionRepository.existsByProviderReference(txRef))
                    .thenReturn(false);
            when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(organisationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(transactionRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            var event = new FlwWebhookEvent();
            event.setEvent(FlwWebhookEvent.CHARGE_COMPLETED);
            event.setData(Map.of(
                    "tx_ref", txRef,
                    "status", "successful",
                    "amount", 15000.0));

            billingService.handleFlutterwaveEvent(event, "{}");

            verify(subscriptionRepository).save(argThat(sub ->
                    sub.getStatus() == Organisation.SubscriptionStatus.ACTIVE));
            verify(transactionRepository).save(argThat(tx ->
                    tx.getStatus() == PaymentTransaction.TransactionStatus.SUCCESS
                    && tx.getProvider() == Subscription.PaymentProvider.FLUTTERWAVE));
        }

        @Test
        @DisplayName("charge.completed: should skip non-successful events")
        void shouldSkipNonSuccessfulChargeCompleted() {
            var event = new FlwWebhookEvent();
            event.setEvent(FlwWebhookEvent.CHARGE_COMPLETED);
            event.setData(Map.of(
                    "tx_ref", "some-ref",
                    "status", "failed",
                    "amount", 15000.0));

            billingService.handleFlutterwaveEvent(event, "{}");

            verify(subscriptionRepository, never()).save(any());
        }

        @Test
        @DisplayName("subscription.cancelled: should mark subscription CANCELLED")
        void shouldCancelOnFlutterwaveSubscriptionCancelled() {
            activeSubscription.setFlutterwaveSubscriptionId("7001");
            when(subscriptionRepository.findByFlutterwaveSubscriptionId("7001"))
                    .thenReturn(Optional.of(activeSubscription));
            when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(organisationRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            var event = new FlwWebhookEvent();
            event.setEvent(FlwWebhookEvent.SUBSCRIPTION_CANCELLED);
            event.setData(Map.of("id", 7001));

            billingService.handleFlutterwaveEvent(event, "{}");

            verify(subscriptionRepository).save(argThat(sub ->
                    sub.getStatus() == Organisation.SubscriptionStatus.CANCELLED));
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("getSubscription() / getBillingPortal()")
    class ReadTests {

        @Test
        @DisplayName("getSubscription: should return current subscription details")
        void shouldReturnSubscriptionDetails() {
            when(subscriptionRepository.findByOrganisationId(orgId))
                    .thenReturn(Optional.of(activeSubscription));

            SubscriptionResponse response = billingService.getSubscription(orgId);

            assertThat(response.getPlan()).isEqualTo(Organisation.SubscriptionPlan.GROWTH);
            assertThat(response.getStatus()).isEqualTo(Organisation.SubscriptionStatus.ACTIVE);
            assertThat(response.isActive()).isTrue();
            assertThat(response.isInTrial()).isFalse();
        }

        @Test
        @DisplayName("getSubscription: should throw if no subscription exists")
        void shouldThrowIfNoSubscription() {
            when(subscriptionRepository.findByOrganisationId(orgId))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> billingService.getSubscription(orgId))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        @DisplayName("getBillingPortal: should include recent transactions and plans")
        void shouldReturnBillingPortal() {
            when(subscriptionRepository.findByOrganisationId(orgId))
                    .thenReturn(Optional.of(activeSubscription));
            when(transactionRepository.findByOrganisationIdOrderByCreatedAtDesc(
                    eq(orgId), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of()));
            when(planCatalog.getAllPlans()).thenReturn(List.of());

            BillingPortalResponse portal = billingService.getBillingPortal(orgId);

            assertThat(portal.getSubscription()).isNotNull();
            assertThat(portal.getRecentTransactions()).isNotNull();
            assertThat(portal.getAvailablePlans()).isNotNull();
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("Subscription lifecycle helpers")
    class LifecycleHelperTests {

        @Test
        @DisplayName("Subscription.isActive: should be true for ACTIVE, TRIAL, GRACE_PERIOD")
        void isActiveShouldCoverAllActiveStatuses() {
            for (Organisation.SubscriptionStatus status : List.of(
                    Organisation.SubscriptionStatus.ACTIVE,
                    Organisation.SubscriptionStatus.TRIAL,
                    Organisation.SubscriptionStatus.GRACE_PERIOD)) {

                Subscription sub = Subscription.builder()
                        .status(status)
                        .trialEndsAt(Instant.now().plus(1, ChronoUnit.DAYS))
                        .gracePeriodEndsAt(Instant.now().plus(1, ChronoUnit.DAYS))
                        .build();

                assertThat(sub.isActive()).as("Status: " + status).isTrue();
            }
        }

        @Test
        @DisplayName("Subscription.isActive: should be false for SUSPENDED and CANCELLED")
        void isActiveShouldBeFalseForInactiveStatuses() {
            for (Organisation.SubscriptionStatus status : List.of(
                    Organisation.SubscriptionStatus.SUSPENDED,
                    Organisation.SubscriptionStatus.CANCELLED)) {

                Subscription sub = Subscription.builder().status(status).build();
                assertThat(sub.isActive()).as("Status: " + status).isFalse();
            }
        }

        @Test
        @DisplayName("Subscription.isTrial: should be false when trial period has passed")
        void isTrialShouldBeFalseWhenExpired() {
            Subscription sub = Subscription.builder()
                    .status(Organisation.SubscriptionStatus.TRIAL)
                    .trialEndsAt(Instant.now().minus(1, ChronoUnit.DAYS)) // Expired
                    .build();

            assertThat(sub.isTrial()).isFalse();
            assertThat(sub.isTrialExpired()).isTrue();
        }

        @Test
        @DisplayName("PaymentTransaction.kobotoNgn: should correctly convert kobo to NGN")
        void shouldConvertKoboToNgn() {
            assertThat(PaymentTransaction.kobotoNgn(500_000L))
                    .isEqualByComparingTo(new BigDecimal("5000.00"));
            assertThat(PaymentTransaction.kobotoNgn(1_500_000L))
                    .isEqualByComparingTo(new BigDecimal("15000.00"));
            assertThat(PaymentTransaction.kobotoNgn(3_500_000L))
                    .isEqualByComparingTo(new BigDecimal("35000.00"));
            assertThat(PaymentTransaction.kobotoNgn(0L))
                    .isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(PaymentTransaction.kobotoNgn(null))
                    .isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("PaymentTransaction.ngnToKobo: should correctly convert NGN to kobo")
        void shouldConvertNgnToKobo() {
            assertThat(PaymentTransaction.ngnToKobo(new BigDecimal("5000")))
                    .isEqualTo(500_000L);
            assertThat(PaymentTransaction.ngnToKobo(new BigDecimal("15000")))
                    .isEqualTo(1_500_000L);
            assertThat(PaymentTransaction.ngnToKobo(new BigDecimal("35000")))
                    .isEqualTo(3_500_000L);
        }
    }
}
