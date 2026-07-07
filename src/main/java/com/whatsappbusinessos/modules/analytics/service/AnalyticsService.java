package com.whatsappbusinessos.modules.analytics.service;

import com.whatsappbusinessos.modules.analytics.dto.AnalyticsDtos.*;
import com.whatsappbusinessos.modules.auth.repository.UserRepository;
import com.whatsappbusinessos.modules.customer.repository.CustomerRepository;
import com.whatsappbusinessos.modules.inbox.entity.Conversation;
import com.whatsappbusinessos.modules.inbox.repository.ConversationRepository;
import com.whatsappbusinessos.modules.inbox.repository.MessageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Analytics service — aggregates metrics for dashboards and reports.
 *
 * Performance strategy:
 * - Results are cached in Redis (TTL: 60 seconds) to avoid query overhead on dashboards
 * - Heavy aggregations run on read replicas in Phase 2+
 * - All queries use organisation_id as the primary filter (index-backed)
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AnalyticsService {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final CustomerRepository customerRepository;
    private final UserRepository userRepository;

    /**
     * Executive dashboard metrics — refreshed every 60 seconds via cache.
     */
    @Cacheable(value = "analytics:dashboard", key = "#organisationId")
    public DashboardMetrics getDashboardMetrics(UUID organisationId) {
        Instant now = Instant.now();
        Instant thirtyDaysAgo = now.minus(30, ChronoUnit.DAYS);
        Instant sevenDaysAgo  = now.minus(7, ChronoUnit.DAYS);
        Instant todayStart    = now.truncatedTo(ChronoUnit.DAYS);

        long totalOpenConversations = conversationRepository
                .countByOrganisationIdAndStatus(organisationId, Conversation.ConversationStatus.OPEN);
        long inProgressConversations = conversationRepository
                .countByOrganisationIdAndStatus(organisationId, Conversation.ConversationStatus.IN_PROGRESS);
        long resolvedToday = conversationRepository
                .countByOrganisationIdAndStatus(organisationId, Conversation.ConversationStatus.RESOLVED);
        long slaBreachedCount = conversationRepository
                .findSlaBreached(organisationId, now, org.springframework.data.domain.Pageable.unpaged())
                .getTotalElements();
        long totalCustomers = customerRepository.countByOrganisationId(organisationId);
        long totalAgents = userRepository.countByOrganisationIdAndActiveTrue(organisationId);

        return DashboardMetrics.builder()
                .organisationId(organisationId)
                .openConversations(totalOpenConversations)
                .inProgressConversations(inProgressConversations)
                .resolvedToday(resolvedToday)
                .slaBreachedConversations(slaBreachedCount)
                .totalCustomers(totalCustomers)
                .activeAgents(totalAgents)
                .generatedAt(now)
                .build();
    }

    /**
     * Agent performance report for a date range.
     */
    public AgentPerformanceReport getAgentPerformance(UUID organisationId, UUID agentId,
                                                        Instant from, Instant to) {
        long assignedCount = conversationRepository
                .countByOrganisationIdAndAssignedAgentId(organisationId, agentId);

        return AgentPerformanceReport.builder()
                .agentId(agentId)
                .organisationId(organisationId)
                .totalConversationsHandled(assignedCount)
                .periodFrom(from)
                .periodTo(to)
                .generatedAt(Instant.now())
                .build();
    }
}
