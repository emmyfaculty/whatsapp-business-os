package com.whatsappbusinessos.modules.automation.entity;

import com.whatsappbusinessos.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Map;

/**
 * Automation rule — configurable trigger → action pairs.
 *
 * Trigger types:
 *   FIRST_MESSAGE    → fires on a customer's very first message to the business
 *   KEYWORD          → fires when message matches configured keyword(s)
 *   AWAY_HOURS       → fires when message arrives outside business hours
 *   FOLLOW_UP_TIMER  → fires X hours after last inbound with no agent reply
 *   CONVERSATION_OPENED → fires when a new conversation is created
 *
 * Action types:
 *   SEND_MESSAGE     → sends a text message to the customer
 *   ASSIGN_AGENT     → assigns to a specific agent or team
 *   ADD_TAG          → adds a tag to the conversation
 *   CLOSE_CONVERSATION → closes the conversation
 *   SEND_TEMPLATE    → sends a WhatsApp-approved template
 *
 * Priority: lower number = higher priority (1 = runs first)
 * Conflict: only the highest-priority matching rule fires per event
 */
@Entity
@Table(
        name = "automation_rules",
        indexes = {
                @Index(name = "idx_automation_org_active_priority",
                        columnList = "organisation_id, is_active, priority"),
        }
)
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class AutomationRule extends BaseEntity {

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false, length = 50)
    private TriggerType triggerType;

    /**
     * Trigger configuration — schema depends on triggerType.
     *
     * KEYWORD:         { "keywords": ["order", "track"], "fuzzy": true }
     * FOLLOW_UP_TIMER: { "hours_after": 2 }
     * AWAY_HOURS:      { "business_hours_start": "09:00", "business_hours_end": "17:00" }
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "trigger_config", columnDefinition = "jsonb")
    private Map<String, Object> triggerConfig;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_type", nullable = false, length = 50)
    private ActionType actionType;

    /**
     * Action configuration — schema depends on actionType.
     *
     * SEND_MESSAGE:  { "message": "Hi! We'll be right with you." }
     * ASSIGN_AGENT:  { "agent_id": "uuid" } or { "strategy": "round_robin" }
     * ADD_TAG:       { "tag": "vip-customer" }
     * SEND_TEMPLATE: { "template_name": "order_confirmation", "language": "en" }
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "action_config", columnDefinition = "jsonb")
    private Map<String, Object> actionConfig;

    @Column(name = "priority", nullable = false)
    @Builder.Default
    private int priority = 100;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private boolean active = true;

    public enum TriggerType {
        FIRST_MESSAGE,
        KEYWORD,
        AWAY_HOURS,
        FOLLOW_UP_TIMER,
        CONVERSATION_OPENED
    }

    public enum ActionType {
        SEND_MESSAGE,
        ASSIGN_AGENT,
        ADD_TAG,
        CLOSE_CONVERSATION,
        SEND_TEMPLATE
    }
}
