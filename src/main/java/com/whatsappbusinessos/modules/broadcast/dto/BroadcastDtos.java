package com.whatsappbusinessos.modules.broadcast.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class BroadcastDtos {

    private BroadcastDtos() {}

    @Getter
    @Setter
    @Schema(description = "Create a broadcast campaign")
    public static class CreateCampaignRequest {

        @NotBlank(message = "Campaign name is required")
        @Size(max = 200)
        @Schema(description = "Campaign name", example = "Eid Promo — Lagos Customers")
        private String name;

        @Schema(description = "WhatsApp-approved template name (required for compliance)",
                example = "eid_promo_v1")
        private String templateName;

        @Schema(description = "Free-form message body (only for non-broadcast use; template required for broadcasts)")
        private String messageBody;

        @Schema(description = """
                Audience filter (resolved at send time):
                {
                  "labels": ["vip"],
                  "last_interaction_before_days": 30,
                  "opt_out": false
                }
                """)
        private Map<String, Object> audienceFilter;

        @Schema(description = "Scheduled delivery time (null = send immediately when launched)",
                example = "2024-12-25T09:00:00Z")
        private Instant scheduledAt;
    }

    @Getter
    @Builder
    @Schema(description = "Broadcast campaign response with delivery metrics")
    public static class CampaignResponse {
        private final UUID id;
        private final String name;
        private final String templateName;
        private final String status;
        private final int totalRecipients;
        private final int sentCount;
        private final int deliveredCount;
        private final int readCount;
        private final int failedCount;

        @Schema(description = "Percentage of sent messages that were delivered", example = "94.7")
        private final double deliveryRate;

        @Schema(description = "Percentage of delivered messages that were read", example = "67.3")
        private final double readRate;

        private final Instant scheduledAt;
        private final Instant startedAt;
        private final Instant completedAt;
        private final Instant createdAt;
    }
}
