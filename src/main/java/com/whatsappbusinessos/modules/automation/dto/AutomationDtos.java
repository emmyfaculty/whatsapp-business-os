package com.whatsappbusinessos.modules.automation.dto;

import com.whatsappbusinessos.modules.automation.entity.AutomationRule;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class AutomationDtos {

    private AutomationDtos() {}

    @Getter
    @Setter
    @Schema(description = "Create or update an automation rule")
    public static class AutomationRuleRequest {

        @NotBlank(message = "Rule name is required")
        @Size(max = 200)
        @Schema(description = "Descriptive name for this rule", example = "Welcome Message - First Contact")
        private String name;

        @Size(max = 500)
        @Schema(description = "Optional description of what this rule does")
        private String description;

        @NotNull(message = "Trigger type is required")
        @Schema(description = "What triggers this rule",
                allowableValues = {"FIRST_MESSAGE", "KEYWORD", "AWAY_HOURS",
                                   "FOLLOW_UP_TIMER", "CONVERSATION_OPENED"})
        private String triggerType;

        @Schema(description = """
                Trigger configuration (depends on triggerType):
                - KEYWORD: { "keywords": ["order", "track"], "fuzzy": true }
                - FOLLOW_UP_TIMER: { "hours_after": 2 }
                - AWAY_HOURS: { "start": "18:00", "end": "09:00" }
                """)
        private Map<String, Object> triggerConfig;

        @NotNull(message = "Action type is required")
        @Schema(description = "What happens when rule fires",
                allowableValues = {"SEND_MESSAGE", "ASSIGN_AGENT", "ADD_TAG",
                                   "CLOSE_CONVERSATION", "SEND_TEMPLATE"})
        private String actionType;

        @Schema(description = """
                Action configuration (depends on actionType):
                - SEND_MESSAGE: { "message": "Hi! We'll be right with you." }
                - ASSIGN_AGENT: { "agent_id": "uuid" }
                - ADD_TAG: { "tag": "inquiry" }
                - SEND_TEMPLATE: { "template_name": "hello_world", "language": "en" }
                """)
        private Map<String, Object> actionConfig;

        @Min(1) @Max(1000)
        @Schema(description = "Priority (1=highest). Only the highest-priority matching rule fires.", example = "10")
        private Integer priority;

        @Schema(description = "Whether the rule is active", defaultValue = "true")
        private Boolean active;
    }

    @Getter
    @Builder
    @Schema(description = "Automation rule response")
    public static class AutomationRuleResponse {
        private final UUID id;
        private final String name;
        private final String description;
        private final AutomationRule.TriggerType triggerType;
        private final Map<String, Object> triggerConfig;
        private final AutomationRule.ActionType actionType;
        private final Map<String, Object> actionConfig;
        private final int priority;
        private final boolean active;
        private final Instant createdAt;
        private final Instant updatedAt;
    }
}
