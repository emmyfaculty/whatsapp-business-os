package com.whatsappbusinessos.modules.billing;

import com.whatsappbusinessos.common.exception.WbosExceptions.BusinessRuleException;
import com.whatsappbusinessos.common.exception.WbosExceptions.SubscriptionPlanException;
import com.whatsappbusinessos.modules.billing.entity.Subscription;
import com.whatsappbusinessos.modules.billing.repository.SubscriptionRepository;
import com.whatsappbusinessos.modules.billing.service.SubscriptionGuard;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * Unit tests for SubscriptionGuard — feature gating and plan limit enforcement.
 */
@DisplayName("SubscriptionGuard Unit Tests")
@ExtendWith(MockitoExtension.class)
class SubscriptionGuardTest {

    @Mock SubscriptionRepository subscriptionRepository;
    @InjectMocks SubscriptionGuard subscriptionGuard;

    private UUID orgId;
    private Organisation organisation;

    @BeforeEach
    void setUp() {
        orgId = UUID.randomUUID();
        organisation = Organisation.builder()
                .name("Test Org")
                .slug("test-org")
                .subscriptionPlan(Organisation.SubscriptionPlan.GROWTH)
                .subscriptionStatus(Organisation.SubscriptionStatus.ACTIVE)
                .build();
        organisation.setOrganisationId(orgId);
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("requireActiveSubscription()")
    class RequireActiveSubscriptionTests {

        @Test
        @DisplayName("should pass for ACTIVE status")
        void shouldPassForActive() {
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);
            assertThatNoException().isThrownBy(
                    () -> subscriptionGuard.requireActiveSubscription(orgId));
        }

        @Test
        @DisplayName("should pass for TRIAL status")
        void shouldPassForTrial() {
            stubSubscriptionWithTrial();
            assertThatNoException().isThrownBy(
                    () -> subscriptionGuard.requireActiveSubscription(orgId));
        }

        @Test
        @DisplayName("should pass for GRACE_PERIOD status")
        void shouldPassForGracePeriod() {
            stubSubscription(Organisation.SubscriptionStatus.GRACE_PERIOD);
            assertThatNoException().isThrownBy(
                    () -> subscriptionGuard.requireActiveSubscription(orgId));
        }

        @Test
        @DisplayName("should throw for SUSPENDED status")
        void shouldThrowForSuspended() {
            stubSubscription(Organisation.SubscriptionStatus.SUSPENDED);
            assertThatThrownBy(() -> subscriptionGuard.requireActiveSubscription(orgId))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessageContaining("suspended");
        }

        @Test
        @DisplayName("should throw for CANCELLED status")
        void shouldThrowForCancelled() {
            stubSubscription(Organisation.SubscriptionStatus.CANCELLED);
            assertThatThrownBy(() -> subscriptionGuard.requireActiveSubscription(orgId))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessageContaining("cancelled");
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("requireFeature()")
    class RequireFeatureTests {

        @Test
        @DisplayName("GROWTH plan: should allow broadcast feature")
        void shouldAllowBroadcastOnGrowth() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.GROWTH);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatNoException().isThrownBy(
                    () -> subscriptionGuard.requireFeature(orgId, "broadcast"));
        }

        @Test
        @DisplayName("STARTER plan: should deny broadcast feature")
        void shouldDenyBroadcastOnStarter() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.STARTER);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatThrownBy(() -> subscriptionGuard.requireFeature(orgId, "broadcast"))
                    .isInstanceOf(SubscriptionPlanException.class)
                    .hasMessageContaining("broadcast");
        }

        @Test
        @DisplayName("BUSINESS plan: should allow API access")
        void shouldAllowApiAccessOnBusiness() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.BUSINESS);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatNoException().isThrownBy(
                    () -> subscriptionGuard.requireFeature(orgId, "api_access"));
        }

        @Test
        @DisplayName("GROWTH plan: should deny API access")
        void shouldDenyApiAccessOnGrowth() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.GROWTH);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatThrownBy(() -> subscriptionGuard.requireFeature(orgId, "api_access"))
                    .isInstanceOf(SubscriptionPlanException.class)
                    .hasMessageContaining("api_access");
        }

        @Test
        @DisplayName("ENTERPRISE plan: should allow white_label feature")
        void shouldAllowWhiteLabelOnEnterprise() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.ENTERPRISE);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatNoException().isThrownBy(
                    () -> subscriptionGuard.requireFeature(orgId, "white_label"));
        }

        @Test
        @DisplayName("BUSINESS plan: should deny white_label feature")
        void shouldDenyWhiteLabelOnBusiness() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.BUSINESS);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatThrownBy(() -> subscriptionGuard.requireFeature(orgId, "white_label"))
                    .isInstanceOf(SubscriptionPlanException.class);
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("assertAgentLimit()")
    class AssertAgentLimitTests {

        @Test
        @DisplayName("STARTER plan: should allow when below 2-agent limit")
        void shouldAllowBelowStarterLimit() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.STARTER);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatNoException().isThrownBy(
                    () -> subscriptionGuard.assertAgentLimit(orgId, 1)); // 1 of 2
        }

        @Test
        @DisplayName("STARTER plan: should throw when at 2-agent limit")
        void shouldThrowAtStarterLimit() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.STARTER);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatThrownBy(() -> subscriptionGuard.assertAgentLimit(orgId, 2)) // 2 of 2
                    .isInstanceOf(SubscriptionPlanException.class)
                    .hasMessageContaining("max_agents");
        }

        @Test
        @DisplayName("GROWTH plan: should allow 7 agents (under limit of 8)")
        void shouldAllowBelowGrowthLimit() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.GROWTH);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatNoException().isThrownBy(
                    () -> subscriptionGuard.assertAgentLimit(orgId, 7));
        }

        @Test
        @DisplayName("GROWTH plan: should throw at 8-agent limit")
        void shouldThrowAtGrowthLimit() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.GROWTH);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatThrownBy(() -> subscriptionGuard.assertAgentLimit(orgId, 8))
                    .isInstanceOf(SubscriptionPlanException.class)
                    .hasMessageContaining("Upgrade");
        }

        @Test
        @DisplayName("ENTERPRISE plan: should allow unlimited agents")
        void shouldAllowUnlimitedOnEnterprise() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.ENTERPRISE);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatNoException().isThrownBy(
                    () -> subscriptionGuard.assertAgentLimit(orgId, 10_000));
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("assertMessageLimit()")
    class AssertMessageLimitTests {

        @Test
        @DisplayName("STARTER plan: should allow below 1000-message limit")
        void shouldAllowBelowStarterMessageLimit() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.STARTER);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatNoException().isThrownBy(
                    () -> subscriptionGuard.assertMessageLimit(orgId, 999));
        }

        @Test
        @DisplayName("STARTER plan: should throw at 1000-message limit")
        void shouldThrowAtStarterMessageLimit() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.STARTER);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatThrownBy(() -> subscriptionGuard.assertMessageLimit(orgId, 1_000))
                    .isInstanceOf(SubscriptionPlanException.class)
                    .hasMessageContaining("monthly_message_limit");
        }

        @Test
        @DisplayName("ENTERPRISE plan: should allow any message count (unlimited)")
        void shouldAllowUnlimitedMessagesOnEnterprise() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.ENTERPRISE);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatNoException().isThrownBy(
                    () -> subscriptionGuard.assertMessageLimit(orgId, 10_000_000L));
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("assertWhatsAppNumberLimit()")
    class AssertWhatsAppNumberLimitTests {

        @Test
        @DisplayName("STARTER plan: should throw when adding second number (limit is 1)")
        void shouldThrowWhenStarterAddingSecondNumber() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.STARTER);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatThrownBy(() -> subscriptionGuard.assertWhatsAppNumberLimit(orgId, 1))
                    .isInstanceOf(SubscriptionPlanException.class)
                    .hasMessageContaining("max_whatsapp_numbers");
        }

        @Test
        @DisplayName("GROWTH plan: should allow 2 numbers (limit is 3)")
        void shouldAllowGrowthAddingThirdNumber() {
            organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.GROWTH);
            stubSubscription(Organisation.SubscriptionStatus.ACTIVE);

            assertThatNoException().isThrownBy(
                    () -> subscriptionGuard.assertWhatsAppNumberLimit(orgId, 2));
        }
    }

    // ─────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────

    private void stubSubscription(Organisation.SubscriptionStatus status) {
        organisation.setSubscriptionStatus(status);
        Subscription sub = Subscription.builder()
                .organisation(organisation)
                .plan(organisation.getSubscriptionPlan())
                .status(status)
                .trialEndsAt(status == Organisation.SubscriptionStatus.TRIAL
                        ? Instant.now().plus(7, ChronoUnit.DAYS) : null)
                .gracePeriodEndsAt(status == Organisation.SubscriptionStatus.GRACE_PERIOD
                        ? Instant.now().plus(3, ChronoUnit.DAYS) : null)
                .build();
        when(subscriptionRepository.findByOrganisationId(orgId)).thenReturn(Optional.of(sub));
    }

    private void stubSubscriptionWithTrial() {
        organisation.setSubscriptionPlan(Organisation.SubscriptionPlan.TRIAL);
        organisation.setSubscriptionStatus(Organisation.SubscriptionStatus.TRIAL);
        Subscription sub = Subscription.builder()
                .organisation(organisation)
                .plan(Organisation.SubscriptionPlan.TRIAL)
                .status(Organisation.SubscriptionStatus.TRIAL)
                .trialEndsAt(Instant.now().plus(7, ChronoUnit.DAYS))
                .build();
        when(subscriptionRepository.findByOrganisationId(orgId)).thenReturn(Optional.of(sub));
    }
}
