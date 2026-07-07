package com.whatsappbusinessos.modules.billing.service;

import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveClient;
import com.whatsappbusinessos.modules.billing.client.flutterwave.FlutterwaveModels.*;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackClient;
import com.whatsappbusinessos.modules.billing.client.paystack.PaystackModels.*;
import com.whatsappbusinessos.modules.organisation.entity.Organisation.SubscriptionPlan;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * PlanSyncService — ensures billing plans exist in both Paystack and Flutterwave
 * on application startup, and loads the provider plan codes into PlanCatalog.
 *
 * Flow:
 *   1. On ApplicationReadyEvent, fetch existing plans from both providers
 *   2. For each of our 3 billable plans (Starter, Growth, Business):
 *      - If a matching plan exists by name → record its code
 *      - If not → create it and record the returned code
 *   3. Codes are stored in PlanCatalog for use during checkout
 *
 * This is idempotent — safe to run on every startup.
 * Plans are matched by exact name to avoid duplicates.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PlanSyncService {

    private final PaystackClient paystackClient;
    private final FlutterwaveClient flutterwaveClient;
    private final PlanCatalog planCatalog;

    private static final List<SubscriptionPlan> BILLABLE_PLANS = List.of(
            SubscriptionPlan.STARTER,
            SubscriptionPlan.GROWTH,
            SubscriptionPlan.BUSINESS
    );

    @EventListener(ApplicationReadyEvent.class)
    public void syncPlansOnStartup() {
        log.info("[BillingSync] Starting plan synchronisation with payment providers...");
        syncPaystackPlans();
        syncFlutterwavePlans();
        log.info("[BillingSync] Plan synchronisation complete");
    }

    // ── Paystack ──────────────────────────────────────────────

    private void syncPaystackPlans() {
        try {
            log.info("[BillingSync] Syncing Paystack plans...");
            var existingPlansResponse = paystackClient.listPlans();

            List<PlanData> existingPlans = (existingPlansResponse != null
                    && existingPlansResponse.getData() != null)
                    ? existingPlansResponse.getData()
                    : List.of();

            for (SubscriptionPlan plan : BILLABLE_PLANS) {
                String planName  = "WBOS " + plan.name() + " Monthly";
                Long   amountKobo = PlanCatalog.PLAN_PRICES_KOBO.get(plan);

                // Check if plan already exists by name
                String existingCode = existingPlans.stream()
                        .filter(p -> planName.equals(p.getName())
                                  && "active".equals(p.getStatus()))
                        .map(PlanData::getPlanCode)
                        .findFirst()
                        .orElse(null);

                if (existingCode != null) {
                    log.info("[BillingSync] Paystack plan '{}' exists: {}", planName, existingCode);
                    planCatalog.setPaystackCode(plan, existingCode);
                } else {
                    // Create it
                    var createRequest = CreatePlanRequest.builder()
                            .name(planName)
                            .amount(amountKobo)
                            .interval("monthly")
                            .currency("NGN")
                            .description("WhatsApp Business OS " + plan.name()
                                    + " plan — ₦" + PlanCatalog.PLAN_PRICES_NGN.get(plan) + "/month")
                            .build();

                    var response = paystackClient.createPlan(createRequest);
                    if (response != null && response.isSuccess() && response.getData() != null) {
                        String newCode = response.getData().getPlanCode();
                        planCatalog.setPaystackCode(plan, newCode);
                        log.info("[BillingSync] Created Paystack plan '{}': {}", planName, newCode);
                    } else {
                        log.error("[BillingSync] Failed to create Paystack plan '{}'", planName);
                    }
                }
            }

        } catch (Exception e) {
            log.error("[BillingSync] Paystack plan sync failed — billing checkout will be unavailable: {}",
                    e.getMessage(), e);
        }
    }

    // ── Flutterwave ───────────────────────────────────────────

    private void syncFlutterwavePlans() {
        try {
            log.info("[BillingSync] Syncing Flutterwave plans...");
            var existingPlansResponse = flutterwaveClient.listPaymentPlans();

            List<FlwPaymentPlan> existingPlans = (existingPlansResponse != null
                    && existingPlansResponse.getData() != null)
                    ? existingPlansResponse.getData()
                    : List.of();

            for (SubscriptionPlan plan : BILLABLE_PLANS) {
                String planName  = "WBOS " + plan.name() + " Monthly";
                Double amountNgn = PlanCatalog.PLAN_PRICES_NGN.get(plan).doubleValue();

                // Check if plan already exists
                String existingId = existingPlans.stream()
                        .filter(p -> planName.equals(p.getName())
                                  && "active".equals(p.getStatus()))
                        .map(p -> String.valueOf(p.getId()))
                        .findFirst()
                        .orElse(null);

                if (existingId != null) {
                    log.info("[BillingSync] Flutterwave plan '{}' exists: id={}", planName, existingId);
                    planCatalog.setFlutterwavePlanId(plan, existingId);
                } else {
                    // Create it
                    var createRequest = CreatePaymentPlanRequest.builder()
                            .name(planName)
                            .amount(amountNgn)
                            .interval("monthly")
                            .duration(0)          // 0 = indefinite
                            .currency("NGN")
                            .build();

                    var response = flutterwaveClient.createPaymentPlan(createRequest);
                    if (response != null && response.isSuccess() && response.getData() != null) {
                        String newId = String.valueOf(response.getData().getId());
                        planCatalog.setFlutterwavePlanId(plan, newId);
                        log.info("[BillingSync] Created Flutterwave plan '{}': id={}", planName, newId);
                    } else {
                        log.error("[BillingSync] Failed to create Flutterwave plan '{}'", planName);
                    }
                }
            }

        } catch (Exception e) {
            log.error("[BillingSync] Flutterwave plan sync failed: {}", e.getMessage(), e);
        }
    }
}
