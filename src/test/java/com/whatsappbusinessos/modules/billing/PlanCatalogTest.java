package com.whatsappbusinessos.modules.billing;

import com.whatsappbusinessos.modules.billing.dto.BillingDtos.PlanResponse;
import com.whatsappbusinessos.modules.billing.service.PlanCatalog;
import com.whatsappbusinessos.modules.organisation.entity.Organisation.SubscriptionPlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for PlanCatalog — plan pricing, limits, and provider code management.
 */
@DisplayName("PlanCatalog Unit Tests")
class PlanCatalogTest {

    private PlanCatalog planCatalog;

    @BeforeEach
    void setUp() {
        planCatalog = new PlanCatalog();
        // Simulate PlanSyncService populating codes
        planCatalog.setPaystackCode(SubscriptionPlan.STARTER,  "PLN_starter_001");
        planCatalog.setPaystackCode(SubscriptionPlan.GROWTH,   "PLN_growth_001");
        planCatalog.setPaystackCode(SubscriptionPlan.BUSINESS, "PLN_business_001");

        planCatalog.setFlutterwavePlanId(SubscriptionPlan.STARTER,  "3001");
        planCatalog.setFlutterwavePlanId(SubscriptionPlan.GROWTH,   "3002");
        planCatalog.setFlutterwavePlanId(SubscriptionPlan.BUSINESS, "3003");
    }

    // ── Pricing correctness ───────────────────────────────────

    @Test
    @DisplayName("STARTER plan should be priced at ₦5,000")
    void starterPlanPricing() {
        assertThat(PlanCatalog.PLAN_PRICES_NGN.get(SubscriptionPlan.STARTER)).isEqualTo(5_000L);
        assertThat(PlanCatalog.PLAN_PRICES_KOBO.get(SubscriptionPlan.STARTER)).isEqualTo(500_000L);
    }

    @Test
    @DisplayName("GROWTH plan should be priced at ₦15,000")
    void growthPlanPricing() {
        assertThat(PlanCatalog.PLAN_PRICES_NGN.get(SubscriptionPlan.GROWTH)).isEqualTo(15_000L);
        assertThat(PlanCatalog.PLAN_PRICES_KOBO.get(SubscriptionPlan.GROWTH)).isEqualTo(1_500_000L);
    }

    @Test
    @DisplayName("BUSINESS plan should be priced at ₦35,000")
    void businessPlanPricing() {
        assertThat(PlanCatalog.PLAN_PRICES_NGN.get(SubscriptionPlan.BUSINESS)).isEqualTo(35_000L);
        assertThat(PlanCatalog.PLAN_PRICES_KOBO.get(SubscriptionPlan.BUSINESS)).isEqualTo(3_500_000L);
    }

    @Test
    @DisplayName("TRIAL and ENTERPRISE plans should have zero price")
    void freeAndEnterprisePlanPricing() {
        assertThat(PlanCatalog.PLAN_PRICES_NGN.get(SubscriptionPlan.TRIAL)).isEqualTo(0L);
        assertThat(PlanCatalog.PLAN_PRICES_NGN.get(SubscriptionPlan.ENTERPRISE)).isEqualTo(0L);
    }

    // ── Plan limits ───────────────────────────────────────────

    @Test
    @DisplayName("STARTER: 2 agents, 1 number, 1K messages, no broadcast")
    void starterPlanLimits() {
        PlanResponse plan = planCatalog.toPlanResponse(SubscriptionPlan.STARTER);
        assertThat(plan.getMaxAgents()).isEqualTo(2);
        assertThat(plan.getMaxWhatsAppNumbers()).isEqualTo(1);
        assertThat(plan.getMonthlyMessages()).isEqualTo(1_000);
        assertThat(plan.isBroadcastEnabled()).isFalse();
        assertThat(plan.isApiAccessEnabled()).isFalse();
    }

    @Test
    @DisplayName("GROWTH: 8 agents, 3 numbers, 50K messages, broadcast enabled")
    void growthPlanLimits() {
        PlanResponse plan = planCatalog.toPlanResponse(SubscriptionPlan.GROWTH);
        assertThat(plan.getMaxAgents()).isEqualTo(8);
        assertThat(plan.getMaxWhatsAppNumbers()).isEqualTo(3);
        assertThat(plan.getMonthlyMessages()).isEqualTo(50_000);
        assertThat(plan.isBroadcastEnabled()).isTrue();
        assertThat(plan.isApiAccessEnabled()).isFalse();
    }

    @Test
    @DisplayName("BUSINESS: 25 agents, 10 numbers, 500K messages, API access")
    void businessPlanLimits() {
        PlanResponse plan = planCatalog.toPlanResponse(SubscriptionPlan.BUSINESS);
        assertThat(plan.getMaxAgents()).isEqualTo(25);
        assertThat(plan.getMaxWhatsAppNumbers()).isEqualTo(10);
        assertThat(plan.getMonthlyMessages()).isEqualTo(500_000);
        assertThat(plan.isBroadcastEnabled()).isTrue();
        assertThat(plan.isApiAccessEnabled()).isTrue();
    }

    // ── Provider codes ────────────────────────────────────────

    @Test
    @DisplayName("getPaystackCode: should return correct code for each plan")
    void paystackCodeRetrieval() {
        assertThat(planCatalog.getPaystackCode(SubscriptionPlan.STARTER)).isEqualTo("PLN_starter_001");
        assertThat(planCatalog.getPaystackCode(SubscriptionPlan.GROWTH)).isEqualTo("PLN_growth_001");
        assertThat(planCatalog.getPaystackCode(SubscriptionPlan.BUSINESS)).isEqualTo("PLN_business_001");
    }

    @Test
    @DisplayName("getPaystackCode: should return null for TRIAL and ENTERPRISE")
    void paystackCodeNullForNonBillable() {
        assertThat(planCatalog.getPaystackCode(SubscriptionPlan.TRIAL)).isNull();
        assertThat(planCatalog.getPaystackCode(SubscriptionPlan.ENTERPRISE)).isNull();
    }

    @Test
    @DisplayName("getFlutterwavePlanId: should return correct ID for each plan")
    void flutterwavePlanIdRetrieval() {
        assertThat(planCatalog.getFlutterwavePlanId(SubscriptionPlan.STARTER)).isEqualTo("3001");
        assertThat(planCatalog.getFlutterwavePlanId(SubscriptionPlan.GROWTH)).isEqualTo("3002");
        assertThat(planCatalog.getFlutterwavePlanId(SubscriptionPlan.BUSINESS)).isEqualTo("3003");
    }

    @Test
    @DisplayName("setPaystackCode: should update code correctly for billable plans")
    void setPaystackCodeUpdates() {
        planCatalog.setPaystackCode(SubscriptionPlan.STARTER, "PLN_new_starter");
        assertThat(planCatalog.getPaystackCode(SubscriptionPlan.STARTER))
                .isEqualTo("PLN_new_starter");
    }

    // ── getAllPlans ───────────────────────────────────────────

    @Test
    @DisplayName("getAllPlans: should return 4 plans (Starter, Growth, Business, Enterprise)")
    void getAllPlansReturnsFourPlans() {
        List<PlanResponse> plans = planCatalog.getAllPlans();
        assertThat(plans).hasSize(4);
        assertThat(plans).extracting(PlanResponse::getPlan)
                .containsExactly(
                        SubscriptionPlan.STARTER,
                        SubscriptionPlan.GROWTH,
                        SubscriptionPlan.BUSINESS,
                        SubscriptionPlan.ENTERPRISE);
    }

    @Test
    @DisplayName("getAllPlans: every plan should have a non-null display name")
    void allPlansHaveDisplayNames() {
        planCatalog.getAllPlans().forEach(plan ->
                assertThat(plan.getDisplayName())
                        .as("Display name for " + plan.getPlan())
                        .isNotNull()
                        .isNotBlank());
    }

    @Test
    @DisplayName("getAllPlans: prices should be in ascending order")
    void planPricesInAscendingOrder() {
        List<PlanResponse> plans = planCatalog.getAllPlans()
                .stream()
                .filter(p -> p.getPriceNgn() > 0)
                .toList();

        for (int i = 0; i < plans.size() - 1; i++) {
            assertThat(plans.get(i).getPriceNgn())
                    .isLessThan(plans.get(i + 1).getPriceNgn());
        }
    }

    // ── toPlanResponse ────────────────────────────────────────

    @ParameterizedTest
    @EnumSource(SubscriptionPlan.class)
    @DisplayName("toPlanResponse: every plan should produce a non-null response")
    void toPlanResponseNonNull(SubscriptionPlan plan) {
        PlanResponse response = planCatalog.toPlanResponse(plan);
        assertThat(response).isNotNull();
        assertThat(response.getPlan()).isEqualTo(plan);
        assertThat(response.getInterval()).isEqualTo("monthly");
    }

    @Test
    @DisplayName("ENTERPRISE plan should have unlimited agents and numbers")
    void enterprisePlanUnlimited() {
        PlanResponse enterprise = planCatalog.toPlanResponse(SubscriptionPlan.ENTERPRISE);
        assertThat(enterprise.getMaxAgents()).isEqualTo(Integer.MAX_VALUE);
        assertThat(enterprise.getMaxWhatsAppNumbers()).isEqualTo(Integer.MAX_VALUE);
    }
}
