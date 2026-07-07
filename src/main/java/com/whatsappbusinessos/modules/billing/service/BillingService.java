package com.whatsappbusinessos.modules.billing.service;

import com.whatsappbusinessos.common.exception.WbosExceptions.*;
import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveClient;
import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveModels;
import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveModels.*;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackClient;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackModels;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackModels.*;
import com.whatsappbusinessos.modules.billing.dto.BillingDtos.*;
import com.whatsappbusinessos.modules.billing.entity.PaymentTransaction;
import com.whatsappbusinessos.modules.billing.entity.Subscription;
import com.whatsappbusinessos.modules.billing.repository.PaymentTransactionRepository;
import com.whatsappbusinessos.modules.billing.repository.SubscriptionRepository;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import com.whatsappbusinessos.modules.organisation.repository.OrganisationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * BillingService — orchestrates the complete subscription lifecycle.
 *
 * Flow overview:
 *
 * 1. TRIAL START (automatic on registration)
 *    createTrialSubscription() → 14-day trial with TRIAL status
 *
 * 2. CHECKOUT (customer picks plan + provider)
 *    initiateCheckout() → creates Paystack/Flutterwave payment session
 *    → returns checkout URL for frontend redirect
 *
 * 3. PAYMENT VERIFIED (callback after redirect)
 *    verifyAndActivate() → verifies with provider → activates subscription
 *    → updates organisation plan → records PaymentTransaction
 *
 * 4. RENEWAL (handled via webhooks)
 *    handlePaystackWebhook() / handleFlutterwaveWebhook()
 *    → charge.success → extend subscription period
 *    → charge.failed  → start grace period (7 days)
 *    → grace expired  → suspend organisation
 *
 * 5. CANCELLATION
 *    cancelSubscription() → disables recurring at provider → marks CANCELLED
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BillingService {

    private final SubscriptionRepository subscriptionRepository;
    private final PaymentTransactionRepository transactionRepository;
    private final OrganisationRepository organisationRepository;
    private final PaystackClient paystackClient;
    private final FlutterwaveClient flutterwaveClient;
    private final PlanCatalog planCatalog;
    private final BillingMetrics billingMetrics;

    @Value("${app.billing.grace-period-days:7}")
    private int gracePeriodDays;

    @Value("${app.billing.trial-period-days:14}")
    private int trialPeriodDays;

    @Value("${app.billing.callback-base-url:https://app.whatsappbusinessos.com}")
    private String callbackBaseUrl;

    // ═══════════════════════════════════════════════════════════
    // TRIAL SUBSCRIPTION
    // ═══════════════════════════════════════════════════════════

    /**
     * Creates a 14-day trial subscription for a newly registered organisation.
     * Called automatically from AuthService.register().
     */
    @Transactional
    public Subscription createTrialSubscription(Organisation organisation) {
        Instant trialEnd = Instant.now().plus(trialPeriodDays, ChronoUnit.DAYS);

        Subscription sub = Subscription.builder()
                .organisation(organisation)
                .plan(Organisation.SubscriptionPlan.TRIAL)
                .status(Organisation.SubscriptionStatus.TRIAL)
                .trialEndsAt(trialEnd)
                .build();

        Subscription saved = subscriptionRepository.save(sub);

        // Sync to organisation entity (denormalised for fast lookups)
        organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.TRIAL);
        organisation.setSubscriptionStatus(Organisation.SubscriptionStatus.TRIAL);
        organisation.setTrialEndsAt(trialEnd);
        organisationRepository.save(organisation);

        log.info("[Billing] Trial subscription created: org={}, ends={}", organisation.getId(), trialEnd);
        return saved;
    }

    // ═══════════════════════════════════════════════════════════
    // READ
    // ═══════════════════════════════════════════════════════════

    public SubscriptionResponse getSubscription(UUID organisationId) {
        Subscription sub = findSubscription(organisationId);
        return toSubscriptionResponse(sub);
    }

    public BillingPortalResponse getBillingPortal(UUID organisationId) {
        Subscription sub = findSubscription(organisationId);

        Page<PaymentTransaction> txPage = transactionRepository
                .findByOrganisationIdOrderByCreatedAtDesc(organisationId, Pageable.ofSize(10));

        return BillingPortalResponse.builder()
                .subscription(toSubscriptionResponse(sub))
                .recentTransactions(txPage.map(this::toTransactionResponse).toList())
                .availablePlans(planCatalog.getAllPlans())
                .build();
    }

    // ═══════════════════════════════════════════════════════════
    // INITIATE CHECKOUT
    // ═══════════════════════════════════════════════════════════

    @Transactional
    @PreAuthorize("hasAuthority('OWNER')")
    public CheckoutResponse initiateCheckout(UUID organisationId,
                                              InitiateSubscriptionRequest request) {
        if (request.getPlan() == Organisation.SubscriptionPlan.TRIAL
                || request.getPlan() == Organisation.SubscriptionPlan.ENTERPRISE) {
            throw new InvalidRequestException(
                    "Cannot initiate checkout for TRIAL or ENTERPRISE plans. " +
                    "Contact sales for Enterprise.");
        }

        Organisation org = findOrganisation(organisationId);
        String callbackUrl = request.getCallbackUrl() != null
                ? request.getCallbackUrl()
                : callbackBaseUrl + "/billing/callback";

        return switch (request.getProvider()) {
            case PAYSTACK    -> initiatePaystackCheckout(org, request, callbackUrl);
            case FLUTTERWAVE -> initiateFlutterwaveCheckout(org, request, callbackUrl);
        };
    }

    // ── Paystack checkout ─────────────────────────────────────

    private CheckoutResponse initiatePaystackCheckout(Organisation org,
                                                        InitiateSubscriptionRequest request,
                                                        String callbackUrl) {
        // Ensure customer exists in Paystack
        String customerCode = ensurePaystackCustomer(org);

        String planCode = planCatalog.getPaystackCode(request.getPlan());
        if (planCode == null) {
            throw new BusinessRuleException(
                    "Paystack plan not initialised for " + request.getPlan()
                    + ". Check PlanSyncService logs.");
        }

        String reference = generateReference(org.getId(), request.getPlan(), "PS");

        var initRequest = InitialiseTransactionRequest.builder()
                .email(getOrgOwnerEmail(org))
                .amount(PlanCatalog.PLAN_PRICES_KOBO.get(request.getPlan()))
                .currency("NGN")
                .reference(reference)
                .plan(planCode)
                .callback_url(callbackUrl + "?provider=PAYSTACK&reference=" + reference)
                .metadata(java.util.Map.of(
                        "organisation_id", org.getId().toString(),
                        "plan",            request.getPlan().name(),
                        "custom_fields", java.util.List.of(
                                java.util.Map.of(
                                        "display_name", "Organisation",
                                        "variable_name", "organisation_name",
                                        "value", org.getName()))
                ))
                .channels(java.util.List.of("card", "bank", "ussd", "bank_transfer"))
                .build();

        var response = paystackClient.initialiseTransaction(initRequest);
        if (response == null || !response.isSuccess() || response.getData() == null) {
            throw new BusinessRuleException("Failed to initialise Paystack transaction");
        }

        billingMetrics.recordCheckoutInitiated(request.getPlan(), Subscription.PaymentProvider.PAYSTACK);
        log.info("[Billing] Paystack checkout initiated: org={}, plan={}, ref={}",
                org.getId(), request.getPlan(), reference);

        return CheckoutResponse.builder()
                .paymentUrl(response.getData().getAuthorizationUrl())
                .reference(reference)
                .provider(Subscription.PaymentProvider.PAYSTACK)
                .accessCode(response.getData().getAccessCode())
                .build();
    }

    // ── Flutterwave checkout ──────────────────────────────────

    private CheckoutResponse initiateFlutterwaveCheckout(Organisation org,
                                                          InitiateSubscriptionRequest request,
                                                          String callbackUrl) {
        String planId = planCatalog.getFlutterwavePlanId(request.getPlan());
        if (planId == null) {
            throw new BusinessRuleException(
                    "Flutterwave plan not initialised for " + request.getPlan()
                    + ". Check PlanSyncService logs.");
        }

        String txRef = generateReference(org.getId(), request.getPlan(), "FW");
        String ownerEmail = getOrgOwnerEmail(org);

        var initRequest = InitiatePaymentRequest.builder()
                .txRef(txRef)
                .amount(PlanCatalog.PLAN_PRICES_NGN.get(request.getPlan()).doubleValue())
                .currency("NGN")
                .redirectUrl(callbackUrl + "?provider=FLUTTERWAVE&tx_ref=" + txRef)
                .paymentOptions("card,banktransfer,ussd")
                .paymentPlan(planId)
                .customer(InitiatePaymentRequest.CustomerInfo.builder()
                        .email(ownerEmail)
                        .name(org.getName())
                        .build())
                .customizations(InitiatePaymentRequest.Customizations.builder()
                        .title("WhatsApp Business OS")
                        .description(planCatalog.toPlanResponse(request.getPlan()).getDisplayName())
                        .build())
                .meta(java.util.Map.of(
                        "organisation_id", org.getId().toString(),
                        "plan",            request.getPlan().name()))
                .build();

        var response = flutterwaveClient.initiatePayment(initRequest);
        if (response == null || !response.isSuccess() || response.getData() == null) {
            throw new BusinessRuleException("Failed to initialise Flutterwave payment");
        }

        billingMetrics.recordCheckoutInitiated(request.getPlan(), Subscription.PaymentProvider.FLUTTERWAVE);
        log.info("[Billing] Flutterwave checkout initiated: org={}, plan={}, tx_ref={}",
                org.getId(), request.getPlan(), txRef);

        return CheckoutResponse.builder()
                .paymentUrl(response.getData().getLink())
                .reference(txRef)
                .provider(Subscription.PaymentProvider.FLUTTERWAVE)
                .build();
    }

    // ═══════════════════════════════════════════════════════════
    // VERIFY & ACTIVATE (after redirect callback)
    // ═══════════════════════════════════════════════════════════

    @Transactional
    public SubscriptionResponse verifyAndActivate(UUID organisationId,
                                                   VerifyPaymentRequest request) {
        // Idempotency: skip if already processed
        if (transactionRepository.existsByProviderReference(request.getReference())) {
            log.info("[Billing] Duplicate verify request — already processed: ref={}",
                    request.getReference());
            return getSubscription(organisationId);
        }

        return switch (request.getProvider()) {
            case PAYSTACK    -> verifyPaystackAndActivate(organisationId, request.getReference());
            case FLUTTERWAVE -> verifyFlutterwaveAndActivate(organisationId, request.getReference());
        };
    }

    // ── Paystack verify ───────────────────────────────────────

    private SubscriptionResponse verifyPaystackAndActivate(UUID organisationId, String reference) {
        var verifyResponse = paystackClient.verifyTransaction(reference);
        if (verifyResponse == null || !verifyResponse.isSuccess()
                || verifyResponse.getData() == null) {
            throw new BusinessRuleException("Could not verify Paystack transaction: " + reference);
        }

        PaystackModels.VerifyTransactionData tx = verifyResponse.getData();
        if (!tx.isSuccessful()) {
            recordFailedTransaction(organisationId, Subscription.PaymentProvider.PAYSTACK,
                    reference, null, tx.getAmount(),
                    "Transaction status: " + tx.getStatus(), tx.toString());
            throw new BusinessRuleException(
                    "Payment was not successful. Status: " + tx.getStatus());
        }

        // Extract plan from metadata
        Organisation.SubscriptionPlan plan = extractPlanFromMetadata(tx.getMetadata());

        // Activate subscription
        Subscription sub = activateSubscription(organisationId,
                Subscription.PaymentProvider.PAYSTACK, plan, tx);

        // Record successful transaction
        recordSuccessfulTransaction(organisationId, Subscription.PaymentProvider.PAYSTACK,
                reference, null, tx.getAmount(), plan, tx.toString());

        billingMetrics.recordSubscriptionActivated(plan, Subscription.PaymentProvider.PAYSTACK);
        billingMetrics.recordPaymentSuccess(plan, Subscription.PaymentProvider.PAYSTACK,
                PlanCatalog.PLAN_PRICES_NGN.getOrDefault(plan, 0L));
        log.info("[Billing] Paystack payment verified and subscription activated: org={}, plan={}",
                organisationId, plan);
        return toSubscriptionResponse(sub);
    }

    // ── Flutterwave verify ────────────────────────────────────

    private SubscriptionResponse verifyFlutterwaveAndActivate(UUID organisationId, String txRef) {
        // Flutterwave: verify by tx_ref
        var verifyResponse = flutterwaveClient.verifyByTxRef(txRef);
        if (verifyResponse == null || !verifyResponse.isSuccess()
                || verifyResponse.getData() == null || verifyResponse.getData().isEmpty()) {
            throw new BusinessRuleException("Could not verify Flutterwave transaction: " + txRef);
        }

        FlutterwaveModels.VerifyTransactionData tx = verifyResponse.getData().get(0);
        if (!tx.isSuccessful()) {
            recordFailedTransaction(organisationId, Subscription.PaymentProvider.FLUTTERWAVE,
                    txRef, null, tx.getAmount() != null
                            ? PaymentTransaction.ngnToKobo(BigDecimal.valueOf(tx.getAmount())) : 0L,
                    "Status: " + tx.getStatus(), tx.toString());
            throw new BusinessRuleException(
                    "Payment was not successful. Status: " + tx.getStatus());
        }

        Organisation.SubscriptionPlan plan = extractPlanFromMeta(tx.getFlwRef());

        Subscription sub = activateFlutterwaveSubscription(organisationId, plan, tx);

        recordSuccessfulTransaction(organisationId, Subscription.PaymentProvider.FLUTTERWAVE,
                txRef, String.valueOf(tx.getId()),
                PaymentTransaction.ngnToKobo(BigDecimal.valueOf(tx.getAmount())),
                plan, tx.toString());

        billingMetrics.recordSubscriptionActivated(plan, Subscription.PaymentProvider.FLUTTERWAVE);
        billingMetrics.recordPaymentSuccess(plan, Subscription.PaymentProvider.FLUTTERWAVE,
                PlanCatalog.PLAN_PRICES_NGN.getOrDefault(plan, 0L));
        log.info("[Billing] Flutterwave payment verified and subscription activated: org={}, plan={}",
                organisationId, plan);
        return toSubscriptionResponse(sub);
    }

    // ═══════════════════════════════════════════════════════════
    // WEBHOOK PROCESSORS
    // ═══════════════════════════════════════════════════════════

    @Transactional
    public void handlePaystackEvent(PaystackWebhookEvent event, String rawPayload) {
        log.info("[Billing] Paystack webhook: event={}", event.getEvent());

        switch (event.getEvent()) {
            case PaystackWebhookEvent.CHARGE_SUCCESS      -> onPaystackChargeSuccess(event, rawPayload);
            case PaystackWebhookEvent.SUBSCRIPTION_CREATE -> onPaystackSubscriptionCreate(event);
            case PaystackWebhookEvent.SUBSCRIPTION_DISABLE,
                 PaystackWebhookEvent.SUBSCRIPTION_NOT_RENEW -> onPaystackSubscriptionDisabled(event);
            case PaystackWebhookEvent.INVOICE_PAYMENT_FAILED -> onPaystackPaymentFailed(event, rawPayload);
            case PaystackWebhookEvent.REFUND               -> onPaystackRefund(event, rawPayload);
            default -> log.debug("[Billing] Unhandled Paystack event: {}", event.getEvent());
        }
    }

    @Transactional
    public void handleFlutterwaveEvent(FlwWebhookEvent event, String rawPayload) {
        log.info("[Billing] Flutterwave webhook: event={}", event.getEvent());

        switch (event.getEvent()) {
            case FlwWebhookEvent.CHARGE_COMPLETED      -> onFlutterwaveChargeCompleted(event, rawPayload);
            case FlwWebhookEvent.SUBSCRIPTION_CANCELLED -> onFlutterwaveSubscriptionCancelled(event);
            default -> log.debug("[Billing] Unhandled Flutterwave event: {}", event.getEvent());
        }
    }

    // ── Paystack event handlers ───────────────────────────────

    private void onPaystackChargeSuccess(PaystackWebhookEvent event, String rawPayload) {
        String reference = event.getReference();
        if (reference == null) return;

        // Idempotency
        if (transactionRepository.existsByProviderReference(reference)) return;

        String subscriptionCode = event.getSubscriptionCode();
        if (subscriptionCode == null) return;

        subscriptionRepository.findByPaystackSubscriptionCode(subscriptionCode)
                .ifPresentOrElse(sub -> {
                    // Extend billing period by 1 month
                    extendBillingPeriod(sub);
                    subscriptionRepository.save(sub);
                    syncOrgStatus(sub);

                    recordSuccessfulTransaction(
                            sub.getOrganisation().getId(),
                            Subscription.PaymentProvider.PAYSTACK,
                            reference, subscriptionCode,
                            extractAmountKobo(event.getData()),
                            sub.getPlan(), rawPayload);

                    billingMetrics.recordPaymentSuccess(sub.getPlan(), Subscription.PaymentProvider.PAYSTACK,
                            PlanCatalog.PLAN_PRICES_NGN.getOrDefault(sub.getPlan(), 0L));
                    log.info("[Billing] Paystack renewal processed: org={}, plan={}",
                            sub.getOrganisation().getId(), sub.getPlan());
                },
                () -> log.warn("[Billing] Paystack charge.success for unknown subscription: {}",
                        subscriptionCode));
    }

    private void onPaystackSubscriptionCreate(PaystackWebhookEvent event) {
        // Update subscription record with Paystack subscription details
        String subscriptionCode = (String) event.getData().get("subscription_code");
        String emailToken       = (String) event.getData().get("email_token");
        String customerCode     = extractCustomerCode(event.getData());

        if (customerCode == null) return;

        subscriptionRepository.findByPaystackCustomerId(customerCode)
                .ifPresent(sub -> {
                    sub.setPaystackSubscriptionCode(subscriptionCode);
                    sub.setPaystackEmailToken(emailToken);
                    subscriptionRepository.save(sub);
                    log.info("[Billing] Paystack subscription linked: code={}", subscriptionCode);
                });
    }

    private void onPaystackSubscriptionDisabled(PaystackWebhookEvent event) {
        String subscriptionCode = event.getSubscriptionCode();
        if (subscriptionCode == null) return;

        subscriptionRepository.findByPaystackSubscriptionCode(subscriptionCode)
                .ifPresent(sub -> {
                    sub.setStatus(Organisation.SubscriptionStatus.CANCELLED);
                    subscriptionRepository.save(sub);
                    syncOrgStatus(sub);
                    log.info("[Billing] Subscription cancelled via Paystack: org={}",
                            sub.getOrganisation().getId());
                });
    }

    private void onPaystackPaymentFailed(PaystackWebhookEvent event, String rawPayload) {
        String subscriptionCode = event.getSubscriptionCode();
        if (subscriptionCode == null) return;

        subscriptionRepository.findByPaystackSubscriptionCode(subscriptionCode)
                .ifPresent(sub -> {
                    startGracePeriod(sub);
                    subscriptionRepository.save(sub);
                    syncOrgStatus(sub);

                    recordFailedTransaction(sub.getOrganisation().getId(),
                            Subscription.PaymentProvider.PAYSTACK,
                            event.getReference(), subscriptionCode,
                            extractAmountKobo(event.getData()),
                            "Invoice payment failed", rawPayload);

                    billingMetrics.recordGracePeriodStarted();
                    billingMetrics.recordPaymentFailed(sub.getPlan(), Subscription.PaymentProvider.PAYSTACK);
                    // TODO: send grace period warning email via NotificationService
                    log.warn("[Billing] Payment failed — grace period started: org={}",
                            sub.getOrganisation().getId());
                });
    }

    private void onPaystackRefund(PaystackWebhookEvent event, String rawPayload) {
        String reference = event.getReference();
        if (reference == null) return;

        transactionRepository.findByProviderReference(reference).ifPresent(tx -> {
            PaymentTransaction refund = PaymentTransaction.builder()
                    .organisationId(tx.getOrganisationId())
                    .provider(Subscription.PaymentProvider.PAYSTACK)
                    .providerReference(reference + "_REFUND")
                    .type(PaymentTransaction.TransactionType.REFUND)
                    .status(PaymentTransaction.TransactionStatus.REVERSED)
                    .amountKobo(tx.getAmountKobo())
                    .amountNgn(tx.getAmountNgn())
                    .currency("NGN")
                    .plan(tx.getPlan())
                    .providerPayload(rawPayload)
                    .build();
            transactionRepository.save(refund);
            billingMetrics.recordRefund(Subscription.PaymentProvider.PAYSTACK);
            log.info("[Billing] Refund recorded: org={}", tx.getOrganisationId());
        });
    }

    // ── Flutterwave event handlers ────────────────────────────

    private void onFlutterwaveChargeCompleted(FlwWebhookEvent event, String rawPayload) {
        if (event.getData() == null) return;

        String txRef   = (String) event.getData().get("tx_ref");
        String status  = (String) event.getData().get("status");
        if (txRef == null || !"successful".equals(status)) return;

        if (transactionRepository.existsByProviderReference(txRef)) return;

        // Find subscription by tx_ref prefix (org ID embedded in reference)
        String orgIdStr = extractOrgIdFromRef(txRef);
        if (orgIdStr == null) return;

        try {
            UUID orgId = UUID.fromString(orgIdStr);
            subscriptionRepository.findByOrganisationId(orgId).ifPresent(sub -> {
                extendBillingPeriod(sub);
                subscriptionRepository.save(sub);
                syncOrgStatus(sub);

                Double amountNgn = (Double) event.getData().get("amount");
                Long amountKobo  = amountNgn != null
                        ? PaymentTransaction.ngnToKobo(BigDecimal.valueOf(amountNgn)) : 0L;

                recordSuccessfulTransaction(orgId, Subscription.PaymentProvider.FLUTTERWAVE,
                        txRef, null, amountKobo, sub.getPlan(), rawPayload);

                billingMetrics.recordPaymentSuccess(sub.getPlan(), Subscription.PaymentProvider.FLUTTERWAVE,
                        PlanCatalog.PLAN_PRICES_NGN.getOrDefault(sub.getPlan(), 0L));
                log.info("[Billing] Flutterwave renewal processed: org={}", orgId);
            });
        } catch (IllegalArgumentException e) {
            log.warn("[Billing] Could not parse org ID from tx_ref: {}", txRef);
        }
    }

    private void onFlutterwaveSubscriptionCancelled(FlwWebhookEvent event) {
        if (event.getData() == null) return;
        Object subIdObj = event.getData().get("id");
        if (subIdObj == null) return;

        String subId = subIdObj.toString();
        subscriptionRepository.findByFlutterwaveSubscriptionId(subId)
                .ifPresent(sub -> {
                    sub.setStatus(Organisation.SubscriptionStatus.CANCELLED);
                    subscriptionRepository.save(sub);
                    syncOrgStatus(sub);
                    log.info("[Billing] Flutterwave subscription cancelled: org={}",
                            sub.getOrganisation().getId());
                });
    }

    // ═══════════════════════════════════════════════════════════
    // CANCEL SUBSCRIPTION
    // ═══════════════════════════════════════════════════════════

    @Transactional
    @PreAuthorize("hasAuthority('OWNER')")
    public SubscriptionResponse cancelSubscription(UUID organisationId,
                                                    CancelSubscriptionRequest request) {
        Subscription sub = findSubscription(organisationId);

        if (sub.getStatus() == Organisation.SubscriptionStatus.CANCELLED) {
            throw new BusinessRuleException("Subscription is already cancelled.");
        }

        // Disable at provider level
        try {
            if (sub.getActiveProvider() == Subscription.PaymentProvider.PAYSTACK
                    && sub.getPaystackSubscriptionCode() != null
                    && sub.getPaystackEmailToken() != null) {
                paystackClient.disableSubscription(
                        sub.getPaystackSubscriptionCode(), sub.getPaystackEmailToken());
            } else if (sub.getActiveProvider() == Subscription.PaymentProvider.FLUTTERWAVE
                    && sub.getFlutterwaveSubscriptionId() != null) {
                flutterwaveClient.cancelSubscription(
                        Long.parseLong(sub.getFlutterwaveSubscriptionId()));
            }
        } catch (Exception e) {
            log.warn("[Billing] Provider-level cancellation failed (proceeding anyway): {}",
                    e.getMessage());
        }

        // Mark cancelled — access continues until period end (non-renewing)
        sub.setStatus(Organisation.SubscriptionStatus.CANCELLED);
        sub = subscriptionRepository.save(sub);
        syncOrgStatus(sub);

        billingMetrics.recordSubscriptionCancelled(sub.getPlan(), sub.getActiveProvider());
        log.info("[Billing] Subscription cancelled: org={}, reason={}",
                organisationId, request.getReason());
        return toSubscriptionResponse(sub);
    }

    // ═══════════════════════════════════════════════════════════
    // BILLING HISTORY
    // ═══════════════════════════════════════════════════════════

    public Page<TransactionResponse> getTransactionHistory(UUID organisationId,
                                                            Pageable pageable) {
        return transactionRepository
                .findByOrganisationIdOrderByCreatedAtDesc(organisationId, pageable)
                .map(this::toTransactionResponse);
    }

    // ═══════════════════════════════════════════════════════════
    // PRIVATE HELPERS
    // ═══════════════════════════════════════════════════════════

    private Subscription activateSubscription(UUID organisationId,
                                               Subscription.PaymentProvider provider,
                                               Organisation.SubscriptionPlan plan,
                                               PaystackModels.VerifyTransactionData tx) {
        Subscription sub = findSubscription(organisationId);
        Instant now = Instant.now();

        sub.setPlan(plan);
        sub.setStatus(Organisation.SubscriptionStatus.ACTIVE);
        sub.setActiveProvider(provider);
        sub.setCurrentPeriodStart(now);
        sub.setCurrentPeriodEnd(now.plus(30, ChronoUnit.DAYS));
        sub.setGracePeriodEndsAt(null);

        // Store Paystack IDs for future webhook matching
        if (tx.getCustomer() != null) {
            sub.setPaystackCustomerId(tx.getCustomer().getCustomerCode());
        }
        if (tx.getAuthorization() != null) {
            sub.setPaystackAuthorizationCode(tx.getAuthorization().getAuthorizationCode());
        }
        if (tx.getSubscription() != null) {
            sub.setPaystackSubscriptionCode(tx.getSubscription().getSubscriptionCode());
            sub.setPaystackEmailToken(tx.getSubscription().getEmailToken());
        }

        Subscription saved = subscriptionRepository.save(sub);
        syncOrgStatus(saved);
        return saved;
    }

    private Subscription activateFlutterwaveSubscription(UUID organisationId,
                                                          Organisation.SubscriptionPlan plan,
                                                          FlutterwaveModels.VerifyTransactionData tx) {
        Subscription sub = findSubscription(organisationId);
        Instant now = Instant.now();

        sub.setPlan(plan);
        sub.setStatus(Organisation.SubscriptionStatus.ACTIVE);
        sub.setActiveProvider(Subscription.PaymentProvider.FLUTTERWAVE);
        sub.setCurrentPeriodStart(now);
        sub.setCurrentPeriodEnd(now.plus(30, ChronoUnit.DAYS));
        sub.setGracePeriodEndsAt(null);
        sub.setFlutterwaveTxRef(tx.getTxRef());

        if (tx.getCustomer() != null) {
            sub.setFlutterwaveCustomerId(String.valueOf(tx.getCustomer().getId()));
        }

        Subscription saved = subscriptionRepository.save(sub);
        syncOrgStatus(saved);
        return saved;
    }

    private void extendBillingPeriod(Subscription sub) {
        Instant now = Instant.now();
        sub.setStatus(Organisation.SubscriptionStatus.ACTIVE);
        sub.setCurrentPeriodStart(now);
        sub.setCurrentPeriodEnd(now.plus(30, ChronoUnit.DAYS));
        sub.setGracePeriodEndsAt(null);
    }

    private void startGracePeriod(Subscription sub) {
        sub.setStatus(Organisation.SubscriptionStatus.GRACE_PERIOD);
        sub.setGracePeriodEndsAt(Instant.now().plus(gracePeriodDays, ChronoUnit.DAYS));
    }

    private void syncOrgStatus(Subscription sub) {
        Organisation org = sub.getOrganisation();
        org.setSubscriptionPlan(sub.getPlan());
        org.setSubscriptionStatus(sub.getStatus());
        organisationRepository.save(org);
    }

    private void recordSuccessfulTransaction(UUID orgId, Subscription.PaymentProvider provider,
                                              String reference, String txId,
                                              Long amountKobo,
                                              Organisation.SubscriptionPlan plan,
                                              String rawPayload) {
        BigDecimal amountNgn = PaymentTransaction.kobotoNgn(amountKobo);
        String invoiceNumber = "INV-" + System.currentTimeMillis();

        PaymentTransaction tx = PaymentTransaction.builder()
                .organisationId(orgId)
                .provider(provider)
                .providerReference(reference)
                .providerTransactionId(txId)
                .type(PaymentTransaction.TransactionType.CHARGE)
                .status(PaymentTransaction.TransactionStatus.SUCCESS)
                .amountKobo(amountKobo)
                .amountNgn(amountNgn)
                .currency("NGN")
                .plan(plan)
                .invoiceNumber(invoiceNumber)
                .providerPayload(rawPayload)
                .build();

        transactionRepository.save(tx);
    }

    private void recordFailedTransaction(UUID orgId, Subscription.PaymentProvider provider,
                                          String reference, String txId,
                                          Long amountKobo, String reason, String rawPayload) {
        PaymentTransaction tx = PaymentTransaction.builder()
                .organisationId(orgId)
                .provider(provider)
                .providerReference(reference != null ? reference : "UNKNOWN_" + System.currentTimeMillis())
                .providerTransactionId(txId)
                .type(PaymentTransaction.TransactionType.CHARGE)
                .status(PaymentTransaction.TransactionStatus.FAILED)
                .amountKobo(amountKobo != null ? amountKobo : 0L)
                .amountNgn(PaymentTransaction.kobotoNgn(amountKobo))
                .currency("NGN")
                .failureReason(reason)
                .providerPayload(rawPayload)
                .build();

        transactionRepository.save(tx);
    }

    private String ensurePaystackCustomer(Organisation org) {
        Subscription sub = findSubscription(org.getId());
        if (sub.getPaystackCustomerId() != null) {
            return sub.getPaystackCustomerId();
        }

        String ownerEmail = getOrgOwnerEmail(org);
        try {
            var response = paystackClient.fetchCustomer(ownerEmail);
            if (response != null && response.isSuccess() && response.getData() != null) {
                String code = response.getData().getCustomerCode();
                sub.setPaystackCustomerId(code);
                subscriptionRepository.save(sub);
                return code;
            }
        } catch (Exception ignored) {}

        // Create new customer
        var createResponse = paystackClient.createCustomer(
                CreateCustomerRequest.builder()
                        .email(ownerEmail)
                        .firstName(org.getName())
                        .lastName("(Owner)")
                        .build());

        if (createResponse != null && createResponse.isSuccess()
                && createResponse.getData() != null) {
            String code = createResponse.getData().getCustomerCode();
            sub.setPaystackCustomerId(code);
            subscriptionRepository.save(sub);
            return code;
        }

        throw new BusinessRuleException("Failed to create Paystack customer for org: " + org.getId());
    }

    private String getOrgOwnerEmail(Organisation org) {
        // In production, fetch owner's email from UserRepository
        // Simplified: use org slug as email domain placeholder
        return "billing-" + org.getId() + "@wbos.internal";
    }

    private String generateReference(UUID orgId, Organisation.SubscriptionPlan plan, String prefix) {
        return "WBOS_" + prefix + "_" + orgId.toString().substring(0, 8)
                + "_" + plan.name() + "_" + System.currentTimeMillis();
    }

    private String extractOrgIdFromRef(String ref) {
        // Reference format: WBOS_FW_<orgId8chars>_PLAN_timestamp
        try {
            String[] parts = ref.split("_");
            if (parts.length >= 3) return parts[2];
        } catch (Exception ignored) {}
        return null;
    }

    private Organisation.SubscriptionPlan extractPlanFromMetadata(
            java.util.Map<String, Object> metadata) {
        if (metadata == null) return Organisation.SubscriptionPlan.STARTER;
        try {
            String planStr = (String) metadata.get("plan");
            if (planStr != null) return Organisation.SubscriptionPlan.valueOf(planStr);
        } catch (Exception ignored) {}
        return Organisation.SubscriptionPlan.STARTER;
    }

    private Organisation.SubscriptionPlan extractPlanFromMeta(String flwRef) {
        // Parse from reference: WBOS_FW_<orgId>_GROWTH_timestamp
        if (flwRef == null) return Organisation.SubscriptionPlan.STARTER;
        try {
            for (Organisation.SubscriptionPlan plan : Organisation.SubscriptionPlan.values()) {
                if (flwRef.contains(plan.name())) return plan;
            }
        } catch (Exception ignored) {}
        return Organisation.SubscriptionPlan.STARTER;
    }

    private Long extractAmountKobo(java.util.Map<String, Object> data) {
        if (data == null) return 0L;
        Object amount = data.get("amount");
        if (amount instanceof Number n) return n.longValue();
        return 0L;
    }

    private String extractCustomerCode(java.util.Map<String, Object> data) {
        if (data == null) return null;
        Object customer = data.get("customer");
        if (customer instanceof java.util.Map<?, ?> customerMap) {
            Object code = customerMap.get("customer_code");
            return code != null ? code.toString() : null;
        }
        return null;
    }

    private Subscription findSubscription(UUID organisationId) {
        return subscriptionRepository.findByOrganisationId(organisationId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Subscription not found for organisation: " + organisationId));
    }

    private Organisation findOrganisation(UUID organisationId) {
        return organisationRepository.findById(organisationId)
                .orElseThrow(() -> new ResourceNotFoundException("Organisation", organisationId));
    }

    // ── Response mappers ──────────────────────────────────────

    private SubscriptionResponse toSubscriptionResponse(Subscription sub) {
        String mgmtUrl = null;
        if (sub.getActiveProvider() == Subscription.PaymentProvider.PAYSTACK
                && sub.getPaystackSubscriptionCode() != null) {
            try {
                var linkResp = paystackClient.generateManageLink(
                        sub.getPaystackSubscriptionCode());
                if (linkResp != null && linkResp.getData() != null) {
                    mgmtUrl = linkResp.getData().get("link");
                }
            } catch (Exception ignored) {}
        }

        return SubscriptionResponse.builder()
                .id(sub.getId())
                .plan(sub.getPlan())
                .planDisplayName(PlanCatalog.PLAN_DISPLAY_NAMES.get(sub.getPlan()))
                .status(sub.getStatus())
                .activeProvider(sub.getActiveProvider())
                .currentPeriodStart(sub.getCurrentPeriodStart())
                .currentPeriodEnd(sub.getCurrentPeriodEnd())
                .trialEndsAt(sub.getTrialEndsAt())
                .gracePeriodEndsAt(sub.getGracePeriodEndsAt())
                .active(sub.isActive())
                .inTrial(sub.isTrial())
                .inGracePeriod(sub.isInGracePeriod())
                .managementUrl(mgmtUrl)
                .build();
    }

    private TransactionResponse toTransactionResponse(PaymentTransaction tx) {
        return TransactionResponse.builder()
                .id(tx.getId())
                .provider(tx.getProvider())
                .providerReference(tx.getProviderReference())
                .type(tx.getType())
                .status(tx.getStatus())
                .amountNgn(tx.getAmountNgn())
                .currency(tx.getCurrency())
                .plan(tx.getPlan())
                .invoiceNumber(tx.getInvoiceNumber())
                .failureReason(tx.getFailureReason())
                .createdAt(tx.getCreatedAt())
                .build();
    }
}
