package com.whatsappbusinessos.modules.analytics.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;
import java.util.UUID;

public final class AnalyticsDtos {

    private AnalyticsDtos() {}

    @Getter
    @Builder
    @Schema(description = "Executive dashboard metrics")
    public static class DashboardMetrics {
        private final UUID organisationId;

        @Schema(description = "Conversations currently open and awaiting response")
        private final long openConversations;

        @Schema(description = "Conversations currently being handled by agents")
        private final long inProgressConversations;

        @Schema(description = "Conversations resolved today")
        private final long resolvedToday;

        @Schema(description = "Conversations that have breached the SLA threshold")
        private final long slaBreachedConversations;

        @Schema(description = "Total customers in CRM")
        private final long totalCustomers;

        @Schema(description = "Active agents in the organisation")
        private final long activeAgents;

        @Schema(description = "When this snapshot was generated")
        private final Instant generatedAt;
    }

    @Getter
    @Builder
    @Schema(description = "Agent performance report for a date range")
    public static class AgentPerformanceReport {
        private final UUID agentId;
        private final UUID organisationId;
        private final long totalConversationsHandled;
        private final Double avgFirstResponseMinutes;
        private final Double avgResolutionMinutes;
        private final long messagesHandled;
        private final Double customerSatisfactionScore;
        private final Instant periodFrom;
        private final Instant periodTo;
        private final Instant generatedAt;
    }
}
