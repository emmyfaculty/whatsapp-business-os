package com.whatsappbusinessos.modules.billing.service;

import com.whatsappbusinessos.common.exception.WbosExceptions.SubscriptionPlanException;
import com.whatsappbusinessos.common.exception.WbosExceptions.BusinessRuleException;
import com.whatsappbusinessos.modules.billing.entity.Subscription;
import com.whatsappbusinessos.modules.billing.repository.SubscriptionRepository;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * SubscriptionGuard — enforces plan-level feature access and hard limits.
 *
 * Called from service methods (not via AOP) to keep the guard logic explicit
 * and testable without proxy complications.
 *
 * Usage:
 *   subscriptionGuard.requireFeature(orgId, "broadcast");
 *   subscriptionGuard.requireActiveSubscription(orgId);
 *   subscriptionGuard.assertAgentLimit(orgId, currentCount);
 *
 * Feature keys (must match PlanCatalog.toPlanResponse fields):
 *   "broadcast"          → Growth+ plans only
 *   "api_access"         → Business+ plans only
 *   "advanced_analytics" → Growth+ plans only
 *   "white_label"        → Enterprise only
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SubscriptionGuard {

    private final SubscriptionRepository subscriptionRepository;

    /**
     * Asserts the organisation has an active subscription (ACTIVE, TRIAL, or GRACE_PERIOD).
     * Suspended and cancelled organisations cannot use the platform.
     */
    public void requireActiveSubscription(UUID organisationId) {
        Subscription sub = getSubscription(organisationId);
        if (!sub.isActive()) {
            throw new BusinessRuleException(
                    "Your subscription is " + sub.getStatus().name().toLowerCase() +
                    ". Please renew your subscription to continue using WhatsApp Business OS.");
        }
    }

    /**
     * Asserts the organisation's plan includes the requested feature.
     */
    public void requireFeature(UUID organisationId, String featureKey) {
        Organisation org = getSubscription(organisationId).getOrganisation();
        if (!org.hasFeature(featureKey)) {
            throw new SubscriptionPlanException(featureKey);
        }
    }

    /**
     * Asserts the organisation has not exceeded their plan's agent limit.
     *
     * @param organisationId org to check
     * @param currentCount   current active agent count (fetched by caller to avoid N+1)
     */
    public void assertAgentLimit(UUID organisationId, long currentCount) {
        Organisation org = getSubscription(organisationId).getOrganisation();
        int maxAgents = org.getMaxAgents();

        if (currentCount >= maxAgents) {
            throw new SubscriptionPlanException(
                    "max_agents (" + maxAgents + "). " +
                    "You currently have " + currentCount + " agents. " +
                    "Upgrade your plan to add more.");
        }
    }

    /**
     * Asserts the organisation has not exceeded their plan's WhatsApp number limit.
     */
    public void assertWhatsAppNumberLimit(UUID organisationId, int currentCount) {
        Organisation org = getSubscription(organisationId).getOrganisation();
        int maxNumbers = org.getMaxWhatsAppNumbers();

        if (currentCount >= maxNumbers) {
            throw new SubscriptionPlanException(
                    "max_whatsapp_numbers (" + maxNumbers + "). " +
                    "Upgrade your plan to connect more numbers.");
        }
    }

    /**
     * Asserts the organisation has not exceeded their monthly message limit.
     * Called before sending any outbound message.
     *
     * @param organisationId org to check
     * @param usedThisMonth  messages sent in the current billing period
     */
    public void assertMessageLimit(UUID organisationId, long usedThisMonth) {
        Organisation org = getSubscription(organisationId).getOrganisation();
        int limit = org.getMonthlyMessageLimit();

        if (limit != Integer.MAX_VALUE && usedThisMonth >= limit) {
            throw new SubscriptionPlanException(
                    "monthly_message_limit (" + limit + "). " +
                    "You have used " + usedThisMonth + " messages this month. " +
                    "Upgrade your plan or wait until next billing period.");
        }
    }

    /**
     * Returns the plan for an organisation — for display/informational use.
     */
    public Organisation.SubscriptionPlan getCurrentPlan(UUID organisationId) {
        return getSubscription(organisationId).getPlan();
    }

    /**
     * Returns whether the organisation is currently in a trial.
     */
    public boolean isInTrial(UUID organisationId) {
        Subscription sub = getSubscription(organisationId);
        return sub.isTrial();
    }

    // ── Private helpers ───────────────────────────────────────

    private Subscription getSubscription(UUID organisationId) {
        return subscriptionRepository.findByOrganisationId(organisationId)
                .orElseThrow(() -> new BusinessRuleException(
                        "No subscription found for organisation. Contact support."));
    }
}
