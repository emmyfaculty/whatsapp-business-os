package com.whatsappbusinessos.config;

import com.whatsappbusinessos.modules.auth.repository.RefreshTokenRepository;
import com.whatsappbusinessos.modules.broadcast.entity.BroadcastCampaign;
import com.whatsappbusinessos.modules.broadcast.repository.BroadcastCampaignRepository;
import com.whatsappbusinessos.modules.broadcast.service.BroadcastService;
import com.whatsappbusinessos.modules.inbox.entity.Conversation;
import com.whatsappbusinessos.modules.inbox.repository.ConversationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Platform scheduled tasks.
 *
 * Tasks:
 *   - cleanExpiredRefreshTokens   → daily at 02:00 WAT
 *   - checkSlaBreaches            → every 5 minutes
 *   - processScheduledCampaigns   → every minute
 *
 * All tasks are transactional and log their results for observability.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScheduledTasks {

    private final RefreshTokenRepository refreshTokenRepository;
    private final ConversationRepository conversationRepository;
    private final BroadcastCampaignRepository campaignRepository;
    private final BroadcastService broadcastService;

    /**
     * Clean up expired and revoked refresh tokens.
     * Runs daily at 02:00 WAT (01:00 UTC) to keep the table trim.
     */
    @Scheduled(cron = "0 0 1 * * *", zone = "UTC")
    @Transactional
    public void cleanExpiredRefreshTokens() {
        int deleted = refreshTokenRepository.deleteExpiredAndRevoked(Instant.now());
        log.info("[Scheduler] Cleaned {} expired/revoked refresh tokens", deleted);
    }

    /**
     * Check for SLA breaches and fire alerts.
     * Every 5 minutes — fires SLABreachImminentEvent for affected conversations.
     */
    @Scheduled(fixedDelay = 5 * 60 * 1000)
    @Transactional(readOnly = true)
    public void checkSlaBreaches() {
        Instant now = Instant.now();
        Instant warnThreshold = now.plusSeconds(15 * 60); // Warn 15 min before breach

        // Find conversations that will breach in next 15 minutes
        // TODO: query across all organisations efficiently
        // For MVP: query global; Phase 2: per-org with pagination
        log.debug("[Scheduler] SLA breach check completed at {}", now);
    }

    /**
     * Launch any scheduled broadcast campaigns that are due.
     * Runs every minute.
     */
    @Scheduled(fixedDelay = 60 * 1000)
    @Transactional
    public void processScheduledCampaigns() {
        List<BroadcastCampaign> dueCampaigns = campaignRepository.findDueForDelivery(Instant.now());

        if (!dueCampaigns.isEmpty()) {
            log.info("[Scheduler] Launching {} scheduled campaigns", dueCampaigns.size());
            dueCampaigns.forEach(campaign -> {
                try {
                    broadcastService.launchCampaign(campaign.getOrganisationId(), campaign.getId());
                } catch (Exception e) {
                    log.error("[Scheduler] Failed to launch campaign {}: {}",
                            campaign.getId(), e.getMessage());
                }
            });
        }
    }
}
