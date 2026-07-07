package com.whatsappbusinessos.modules.billing.service;

import com.whatsappbusinessos.modules.billing.dto.BillingDtos.PlanResponse;
import com.whatsappbusinessos.modules.organisation.entity.Organisation.SubscriptionPlan;
import lombok.Getter;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * PlanCatalog — single source of truth for plan pricing, limits, and
 * external provider plan codes.
 *
 * Provider plan codes are populated at startup by PlanSyncService,
 * which creates the plans in Paystack/Flutterwave if they don't exist
 * and stores the returned codes here.
 *
 * Pricing (BRD §2.5.1):
 *   STARTER   → ₦5,000/month
 *   GROWTH    → ₦15,000/month
 *   BUSINESS  → ₦35,000/month
 *   ENTERPRISE → Custom (no automated checkout)
 */
@Getter
@Component
public class PlanCatalog {

    // ── Plan pricing in NGN ───────────────────────────────────

    public static final Map<SubscriptionPlan, Long> PLAN_PRICES_NGN = Map.of(
            SubscriptionPlan.TRIAL,      0L,
            SubscriptionPlan.STARTER,    5_000L,
            SubscriptionPlan.GROWTH,     15_000L,
            SubscriptionPlan.BUSINESS,   35_000L,
            SubscriptionPlan.ENTERPRISE, 0L    // Custom — not via self-serve
    );

    public static final Map<SubscriptionPlan, Long> PLAN_PRICES_KOBO = Map.of(
            SubscriptionPlan.TRIAL,      0L,
            SubscriptionPlan.STARTER,    500_000L,
            SubscriptionPlan.GROWTH,     1_500_000L,
            SubscriptionPlan.BUSINESS,   3_500_000L,
            SubscriptionPlan.ENTERPRISE, 0L
    );

    public static final Map<SubscriptionPlan, String> PLAN_DISPLAY_NAMES = Map.of(
            SubscriptionPlan.TRIAL,      "Free Trial",
            SubscriptionPlan.STARTER,    "Starter — ₦5,000/month",
            SubscriptionPlan.GROWTH,     "Growth — ₦15,000/month",
            SubscriptionPlan.BUSINESS,   "Business — ₦35,000/month",
            SubscriptionPlan.ENTERPRISE, "Enterprise — Custom Pricing"
    );

    // ── Provider plan codes (populated at startup) ────────────

    // Paystack plan codes (PLN_xxx) — set by PlanSyncService
    private String paystackStarterCode;
    private String paystackGrowthCode;
    private String paystackBusinessCode;

    // Flutterwave plan IDs — set by PlanSyncService
    private String flutterwaveStarterPlanId;
    private String flutterwaveGrowthPlanId;
    private String flutterwaveBusinessPlanId;

    public void setPaystackCode(SubscriptionPlan plan, String code) {
        switch (plan) {
            case STARTER  -> paystackStarterCode  = code;
            case GROWTH   -> paystackGrowthCode   = code;
            case BUSINESS -> paystackBusinessCode = code;
            default -> {}
        }
    }

    public String getPaystackCode(SubscriptionPlan plan) {
        return switch (plan) {
            case STARTER  -> paystackStarterCode;
            case GROWTH   -> paystackGrowthCode;
            case BUSINESS -> paystackBusinessCode;
            default -> null;
        };
    }

    public void setFlutterwavePlanId(SubscriptionPlan plan, String id) {
        switch (plan) {
            case STARTER  -> flutterwaveStarterPlanId  = id;
            case GROWTH   -> flutterwaveGrowthPlanId   = id;
            case BUSINESS -> flutterwaveBusinessPlanId = id;
            default -> {}
        }
    }

    public String getFlutterwavePlanId(SubscriptionPlan plan) {
        return switch (plan) {
            case STARTER  -> flutterwaveStarterPlanId;
            case GROWTH   -> flutterwaveGrowthPlanId;
            case BUSINESS -> flutterwaveBusinessPlanId;
            default -> null;
        };
    }

    public List<PlanResponse> getAllPlans() {
        return List.of(
                toPlanResponse(SubscriptionPlan.STARTER),
                toPlanResponse(SubscriptionPlan.GROWTH),
                toPlanResponse(SubscriptionPlan.BUSINESS),
                toPlanResponse(SubscriptionPlan.ENTERPRISE)
        );
    }

    public PlanResponse toPlanResponse(SubscriptionPlan plan) {
        return PlanResponse.builder()
                .plan(plan)
                .displayName(PLAN_DISPLAY_NAMES.get(plan))
                .priceNgn(PLAN_PRICES_NGN.get(plan))
                .interval("monthly")
                .maxAgents(getMaxAgents(plan))
                .maxWhatsAppNumbers(getMaxNumbers(plan))
                .monthlyMessages(getMonthlyMessages(plan))
                .broadcastEnabled(plan != SubscriptionPlan.STARTER && plan != SubscriptionPlan.TRIAL)
                .apiAccessEnabled(plan == SubscriptionPlan.BUSINESS || plan == SubscriptionPlan.ENTERPRISE)
                .advancedAnalytics(plan != SubscriptionPlan.STARTER && plan != SubscriptionPlan.TRIAL)
                .paystackPlanCode(getPaystackCode(plan))
                .flutterwavePlanId(getFlutterwavePlanId(plan))
                .build();
    }

    private int getMaxAgents(SubscriptionPlan plan) {
        return switch (plan) {
            case STARTER  -> 2;
            case GROWTH   -> 8;
            case BUSINESS -> 25;
            default       -> Integer.MAX_VALUE;
        };
    }

    private int getMaxNumbers(SubscriptionPlan plan) {
        return switch (plan) {
            case STARTER  -> 1;
            case GROWTH   -> 3;
            case BUSINESS -> 10;
            default       -> Integer.MAX_VALUE;
        };
    }

    private int getMonthlyMessages(SubscriptionPlan plan) {
        return switch (plan) {
            case STARTER  -> 1_000;
            case GROWTH   -> 50_000;
            case BUSINESS -> 500_000;
            default       -> Integer.MAX_VALUE;
        };
    }
}
