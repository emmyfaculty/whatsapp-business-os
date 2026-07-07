package com.whatsappbusinessos.modules.billing.service;

import com.whatsappbusinessos.modules.billing.repository.SubscriptionRepository;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import com.whatsappbusinessos.modules.organisation.repository.OrganisationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * SubscriptionLifecycleScheduler — handles time-based subscription transitions.
 *
 * Schedules:
 *   - Trial expiry check:       daily at 09:00 WAT (08:00 UTC)
 *   - Grace period expiry check: every 4 hours
 *
 * On trial expiry:
 *   - Status: TRIAL → SUSPENDED (no payment means no access)
 *   - TODO: send "Your trial has expired" email
 *
 * On grace period expiry:
 *   - Status: GRACE_PERIOD → SUSPENDED
 *   - Feature gating blocks access in SecurityConfig
 *   - TODO: send "Account suspended" email
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionLifecycleScheduler {

    private final SubscriptionRepository subscriptionRepository;
    private final OrganisationRepository organisationRepository;

    // ── Trial expiry ──────────────────────────────────────────

    @Scheduled(cron = "0 0 8 * * *", zone = "UTC")  // 09:00 WAT = 08:00 UTC
    @Transactional
    public void expireTrials() {
        Instant now = Instant.now();

        var expiredTrials = subscriptionRepository
                .findByStatusAndTrialEndsAtBefore(Organisation.SubscriptionStatus.TRIAL, now);

        if (expiredTrials.isEmpty()) {
            log.debug("[LifecycleScheduler] No expired trials found");
            return;
        }

        log.info("[LifecycleScheduler] Expiring {} trial subscription(s)", expiredTrials.size());

        expiredTrials.forEach(sub -> {
            sub.setStatus(Organisation.SubscriptionStatus.SUSPENDED);
            subscriptionRepository.save(sub);

            // Sync to organisation for fast plan-check
            Organisation org = sub.getOrganisation();
            org.setSubscriptionStatus(Organisation.SubscriptionStatus.SUSPENDED);
            organisationRepository.save(org);

            log.info("[LifecycleScheduler] Trial expired → SUSPENDED: org={}",
                    org.getId());
            // TODO: publish TrialExpiredEvent → NotificationService → email
        });
    }

    // ── Grace period expiry ───────────────────────────────────

    @Scheduled(fixedDelay = 4 * 60 * 60 * 1000)   // every 4 hours
    @Transactional
    public void expireGracePeriods() {
        Instant now = Instant.now();

        var expiredGrace = subscriptionRepository
                .findByStatusAndGracePeriodEndsAtBefore(
                        Organisation.SubscriptionStatus.GRACE_PERIOD, now);

        if (expiredGrace.isEmpty()) {
            log.debug("[LifecycleScheduler] No expired grace periods found");
            return;
        }

        log.info("[LifecycleScheduler] Suspending {} organisation(s) — grace period expired",
                expiredGrace.size());

        expiredGrace.forEach(sub -> {
            sub.setStatus(Organisation.SubscriptionStatus.SUSPENDED);
            subscriptionRepository.save(sub);

            Organisation org = sub.getOrganisation();
            org.setSubscriptionStatus(Organisation.SubscriptionStatus.SUSPENDED);
            organisationRepository.save(org);

            log.warn("[LifecycleScheduler] Grace period expired → SUSPENDED: org={}",
                    org.getId());
            // TODO: publish GracePeriodExpiredEvent → NotificationService → urgent email
        });
    }
}
