package com.whatsappbusinessos.modules.billing.controller;

import com.whatsappbusinessos.common.response.ApiResponse;
import com.whatsappbusinessos.common.response.PagedResponse;
import com.whatsappbusinessos.common.util.SecurityUtils;
import com.whatsappbusinessos.modules.billing.dto.BillingDtos.*;
import com.whatsappbusinessos.modules.billing.service.BillingService;
import com.whatsappbusinessos.modules.billing.service.BillingWebhookService;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackClient;
import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveClient;
import com.whatsappbusinessos.modules.whatsapp.webhook.RawBodyCachingFilter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/billing")
@RequiredArgsConstructor
@Tag(name = "Billing", description = "Subscription management, checkout, and payment history")
public class BillingController {

    private final BillingService billingService;
    private final BillingWebhookService webhookService;

    // ── Plans ─────────────────────────────────────────────────

    @GetMapping("/plans")
    @Operation(
            summary = "List all subscription plans",
            description = """
                    Returns all available plans with pricing, limits, and current
                    Paystack/Flutterwave plan codes.
                    
                    **Plan pricing (NGN/month):**
                    - Starter:    ₦5,000  — 2 agents, 1 WhatsApp number
                    - Growth:     ₦15,000 — 8 agents, 3 numbers, broadcasts
                    - Business:   ₦35,000 — 25 agents, 10 numbers, API access
                    - Enterprise: Custom  — Unlimited, white-label, SLA
                    """
    )
    public ResponseEntity<ApiResponse<List<PlanResponse>>> listPlans() {
        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(billingService.getBillingPortal(orgId).getAvailablePlans()));
    }

    // ── Subscription ──────────────────────────────────────────

    @GetMapping("/subscription")
    @Operation(
            summary = "Get current subscription",
            description = "Returns the organisation's current plan, status, billing period, and management URL."
    )
    public ResponseEntity<ApiResponse<SubscriptionResponse>> getSubscription() {
        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(billingService.getSubscription(orgId)));
    }

    @GetMapping("/portal")
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    @Operation(
            summary = "Billing portal summary",
            description = "Returns subscription, recent transactions, and available plans in one call."
    )
    public ResponseEntity<ApiResponse<BillingPortalResponse>> getBillingPortal() {
        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(billingService.getBillingPortal(orgId)));
    }

    // ── Checkout ──────────────────────────────────────────────

    @PostMapping("/subscribe")
    @PreAuthorize("hasAuthority('OWNER')")
    @Operation(
            summary = "Initiate subscription checkout",
            description = """
                    Creates a payment session with Paystack or Flutterwave and returns a
                    `paymentUrl` to redirect the customer to complete checkout.
                    
                    **Flow:**
                    1. Call this endpoint with `plan` and `provider`
                    2. Redirect customer to `paymentUrl`
                    3. Provider redirects back to your `callbackUrl` with reference
                    4. Call `POST /billing/verify` with the reference to activate
                    
                    **Supported payment methods (via providers):**
                    - Card (Visa, Mastercard, Verve)
                    - Bank transfer
                    - USSD (*737#, *770#)
                    """
    )
    public ResponseEntity<ApiResponse<CheckoutResponse>> initiateCheckout(
            @Valid @RequestBody InitiateSubscriptionRequest request) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success(
                        billingService.initiateCheckout(orgId, request),
                        "Checkout session created. Redirect customer to paymentUrl."));
    }

    @PostMapping("/verify")
    @Operation(
            summary = "Verify payment and activate subscription",
            description = """
                    Call this after the customer returns from the payment provider.
                    Verifies the transaction with the provider and activates the subscription.
                    
                    **Idempotent:** safe to call multiple times with the same reference.
                    """
    )
    public ResponseEntity<ApiResponse<SubscriptionResponse>> verifyPayment(
            @Valid @RequestBody VerifyPaymentRequest request) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(
                billingService.verifyAndActivate(orgId, request),
                "Payment verified. Subscription activated."));
    }

    // ── Cancellation ──────────────────────────────────────────

    @PostMapping("/cancel")
    @PreAuthorize("hasAuthority('OWNER')")
    @Operation(
            summary = "Cancel subscription",
            description = """
                    Cancels the recurring subscription at the provider level.
                    Access continues until the end of the current billing period.
                    Data is retained for 90 days after cancellation (NDPR policy).
                    """
    )
    public ResponseEntity<ApiResponse<SubscriptionResponse>> cancelSubscription(
            @RequestBody(required = false) CancelSubscriptionRequest request) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        CancelSubscriptionRequest req = request != null ? request : new CancelSubscriptionRequest();
        return ResponseEntity.ok(ApiResponse.success(
                billingService.cancelSubscription(orgId, req),
                "Subscription cancelled. Access continues until period end."));
    }

    // ── Transaction History ───────────────────────────────────

    @GetMapping("/transactions")
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    @Operation(
            summary = "Billing transaction history",
            description = "Returns paginated payment history with invoice numbers for FIRS compliance."
    )
    public ResponseEntity<ApiResponse<PagedResponse<TransactionResponse>>> getTransactions(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        UUID orgId = SecurityUtils.getCurrentOrganisationId();
        return ResponseEntity.ok(ApiResponse.success(
                PagedResponse.of(billingService.getTransactionHistory(
                        orgId, PageRequest.of(page, size)))));
    }

    // ── Webhooks ──────────────────────────────────────────────

    @PostMapping("/webhooks/paystack")
    @Operation(
            summary = "Paystack payment webhook receiver",
            description = """
                    Receives webhook events from Paystack.
                    Validates x-paystack-signature (HMAC-SHA512) before processing.
                    
                    **Handled events:**
                    - `charge.success`           → extend subscription period
                    - `invoice.payment_failed`   → start 7-day grace period
                    - `subscription.create`      → link subscription code
                    - `subscription.disable`     → cancel subscription
                    - `refund`                   → record refund transaction
                    
                    Register this URL in your Paystack Dashboard → Settings → Webhooks.
                    """
    )
    public ResponseEntity<String> paystackWebhook(
            @RequestBody String payload,
            @RequestHeader(value = "x-paystack-signature", required = false) String signature,
            HttpServletRequest request) {

        byte[] rawBody = (byte[]) request.getAttribute(RawBodyCachingFilter.RAW_BODY_ATTRIBUTE);
        if (rawBody == null) rawBody = payload.getBytes();

        boolean accepted = webhookService.processPaystackWebhook(rawBody, signature, payload);

        return accepted
                ? ResponseEntity.ok("OK")
                : ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid signature");
    }

    @PostMapping("/webhooks/flutterwave")
    @Operation(
            summary = "Flutterwave payment webhook receiver",
            description = """
                    Receives webhook events from Flutterwave.
                    Validates verif-hash header before processing.
                    
                    **Handled events:**
                    - `charge.completed`         → extend subscription period
                    - `subscription.cancelled`   → cancel subscription
                    
                    Register this URL in your Flutterwave Dashboard → API Settings → Webhooks.
                    """
    )
    public ResponseEntity<String> flutterwaveWebhook(
            @RequestBody String payload,
            @RequestHeader(value = "verif-hash", required = false) String verifHash) {

        boolean accepted = webhookService.processFlutterwaveWebhook(verifHash, payload);

        return accepted
                ? ResponseEntity.ok("OK")
                : ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid hash");
    }
}
