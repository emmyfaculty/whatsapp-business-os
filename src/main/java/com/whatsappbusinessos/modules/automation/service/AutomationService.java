package com.whatsappbusinessos.modules.automation.service;

import com.whatsappbusinessos.common.exception.WbosExceptions.*;
import com.whatsappbusinessos.modules.automation.dto.AutomationDtos.*;
import com.whatsappbusinessos.modules.automation.entity.AutomationRule;
import com.whatsappbusinessos.modules.automation.repository.AutomationRuleRepository;
import com.whatsappbusinessos.modules.inbox.entity.Conversation;
import com.whatsappbusinessos.modules.inbox.entity.Message;
import com.whatsappbusinessos.modules.inbox.repository.ConversationRepository;
import com.whatsappbusinessos.modules.inbox.repository.MessageRepository;
import com.whatsappbusinessos.modules.whatsapp.client.WhatsAppBspClient;
import com.whatsappbusinessos.modules.whatsapp.dto.WhatsAppDtos.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Automation engine — evaluates rules and executes configured actions.
 *
 * Evaluation strategy:
 *   1. Load active rules for organisation, sorted by priority ASC
 *   2. For each rule, evaluate the trigger condition against the event
 *   3. First matching rule fires its action (highest priority wins)
 *   4. Subsequent rules are skipped (break-on-first-match)
 *
 * This is called by MessageService after persisting each inbound message.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class AutomationService {

    private final AutomationRuleRepository ruleRepository;
    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final WhatsAppBspClient bspClient;

    // ── Rule CRUD ─────────────────────────────────────────────

    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    public AutomationRuleResponse createRule(UUID organisationId, AutomationRuleRequest request) {
        if (ruleRepository.existsByOrganisationIdAndNameIgnoreCase(organisationId, request.getName())) {
            throw new DuplicateResourceException("AutomationRule", "name", request.getName());
        }

        AutomationRule rule = AutomationRule.builder()
                .name(request.getName())
                .description(request.getDescription())
                .triggerType(AutomationRule.TriggerType.valueOf(request.getTriggerType().toUpperCase()))
                .triggerConfig(request.getTriggerConfig())
                .actionType(AutomationRule.ActionType.valueOf(request.getActionType().toUpperCase()))
                .actionConfig(request.getActionConfig())
                .priority(request.getPriority() != null ? request.getPriority() : 100)
                .active(request.getActive() != null ? request.getActive() : true)
                .organisationId(organisationId)
                .build();

        return toResponse(ruleRepository.save(rule));
    }

    public List<AutomationRuleResponse> listRules(UUID organisationId) {
        return ruleRepository
                .findByOrganisationIdAndActiveTrueOrderByPriorityAsc(organisationId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    public AutomationRuleResponse updateRule(UUID organisationId, UUID ruleId,
                                              AutomationRuleRequest request) {
        AutomationRule rule = ruleRepository.findById(ruleId)
                .filter(r -> r.getOrganisationId().equals(organisationId))
                .orElseThrow(() -> new ResourceNotFoundException("AutomationRule", ruleId));

        if (request.getName() != null)        rule.setName(request.getName());
        if (request.getDescription() != null) rule.setDescription(request.getDescription());
        if (request.getTriggerConfig() != null) rule.setTriggerConfig(request.getTriggerConfig());
        if (request.getActionConfig() != null)  rule.setActionConfig(request.getActionConfig());
        if (request.getPriority() != null)    rule.setPriority(request.getPriority());
        if (request.getActive() != null)      rule.setActive(request.getActive());

        return toResponse(ruleRepository.save(rule));
    }

    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    public void deleteRule(UUID organisationId, UUID ruleId) {
        AutomationRule rule = ruleRepository.findById(ruleId)
                .filter(r -> r.getOrganisationId().equals(organisationId))
                .orElseThrow(() -> new ResourceNotFoundException("AutomationRule", ruleId));
        ruleRepository.delete(rule);
    }

    // ── Rule Evaluation Engine ────────────────────────────────

    /**
     * Evaluate all active rules for an inbound message.
     * Called asynchronously after message is persisted.
     */
    public void evaluateForInboundMessage(UUID organisationId, Conversation conversation,
                                           Message inboundMessage, boolean isFirstMessage) {
        List<AutomationRule> activeRules = ruleRepository
                .findByOrganisationIdAndActiveTrueOrderByPriorityAsc(organisationId);

        for (AutomationRule rule : activeRules) {
            if (matchesTrigger(rule, conversation, inboundMessage, isFirstMessage)) {
                log.info("Automation rule '{}' (id={}) triggered for conversation={}",
                        rule.getName(), rule.getId(), conversation.getId());
                executeAction(rule, conversation, inboundMessage);
                break; // Only first matching rule fires
            }
        }
    }

    // ── Trigger matching ──────────────────────────────────────

    private boolean matchesTrigger(AutomationRule rule, Conversation conversation,
                                    Message message, boolean isFirstMessage) {
        return switch (rule.getTriggerType()) {
            case FIRST_MESSAGE       -> isFirstMessage;
            case KEYWORD             -> matchesKeyword(rule, message);
            case AWAY_HOURS          -> isOutsideBusinessHours(rule);
            case CONVERSATION_OPENED -> conversation.getUnreadCount() == 1; // Fresh conversation
            case FOLLOW_UP_TIMER     -> false; // Handled by scheduled task, not real-time
        };
    }

    private boolean matchesKeyword(AutomationRule rule, Message message) {
        if (message.getContent() == null || rule.getTriggerConfig() == null) return false;

        @SuppressWarnings("unchecked")
        List<String> keywords = (List<String>) rule.getTriggerConfig().get("keywords");
        if (keywords == null || keywords.isEmpty()) return false;

        boolean fuzzy = Boolean.TRUE.equals(rule.getTriggerConfig().get("fuzzy"));
        String messageText = message.getContent().toLowerCase();

        return keywords.stream().anyMatch(keyword -> {
            String kw = keyword.toLowerCase();
            return fuzzy ? messageText.contains(kw) : messageText.equals(kw);
        });
    }

    private boolean isOutsideBusinessHours(AutomationRule rule) {
        if (rule.getTriggerConfig() == null) return false;
        // Simplified — production should use org timezone
        String start = (String) rule.getTriggerConfig().get("start");
        String end   = (String) rule.getTriggerConfig().get("end");
        if (start == null || end == null) return false;

        java.time.LocalTime now = java.time.LocalTime.now();
        java.time.LocalTime startTime = java.time.LocalTime.parse(start);
        java.time.LocalTime endTime   = java.time.LocalTime.parse(end);

        if (startTime.isBefore(endTime)) {
            // Same-day range: outside if before start OR after end
            return now.isBefore(startTime) || now.isAfter(endTime);
        } else {
            // Overnight range (e.g. 18:00–09:00): outside = between end and start
            return now.isBefore(startTime) && now.isAfter(endTime);
        }
    }

    // ── Action execution ──────────────────────────────────────

    private void executeAction(AutomationRule rule, Conversation conversation, Message trigger) {
        try {
            switch (rule.getActionType()) {
                case SEND_MESSAGE  -> executeSendMessage(rule, conversation);
                case ASSIGN_AGENT  -> executeAssignAgent(rule, conversation);
                case ADD_TAG       -> executeAddTag(rule, conversation);
                case CLOSE_CONVERSATION -> executeClose(conversation);
                case SEND_TEMPLATE -> executeSendTemplate(rule, conversation);
            }
            log.info("Automation action {} executed for conversation={}",
                    rule.getActionType(), conversation.getId());
        } catch (Exception e) {
            log.error("Automation action failed for rule={}, conversation={}: {}",
                    rule.getId(), conversation.getId(), e.getMessage(), e);
        }
    }

    private void executeSendMessage(AutomationRule rule, Conversation conversation) {
        String messageText = (String) rule.getActionConfig().get("message");
        if (messageText == null || messageText.isBlank()) return;

        SendMessageResponse response = bspClient.sendTextMessage(
                SendTextRequest.builder()
                        .phoneNumberId(conversation.getWhatsAppNumberId())
                        .recipientPhone(conversation.getCustomer().getPhoneNumber())
                        .message(messageText)
                        .build());

        if (response.isSuccessful()) {
            // Persist as automated outbound message
            Message autoMsg = Message.builder()
                    .conversation(conversation)
                    .direction(Message.Direction.OUTBOUND)
                    .content(messageText)
                    .messageType(Message.MessageType.TEXT)
                    .waMessageId(response.getWaMessageId())
                    .deliveryStatus(Message.DeliveryStatus.SENT)
                    .automated(true)
                    .organisationId(conversation.getOrganisationId())
                    .build();
            messageRepository.save(autoMsg);
        }
    }

    private void executeAssignAgent(AutomationRule rule, Conversation conversation) {
        Object agentIdObj = rule.getActionConfig().get("agent_id");
        if (agentIdObj == null) return;
        UUID agentId = UUID.fromString(agentIdObj.toString());
        conversation.setAssignedAgentId(agentId);
        conversationRepository.save(conversation);
    }

    private void executeAddTag(AutomationRule rule, Conversation conversation) {
        String tag = (String) rule.getActionConfig().get("tag");
        if (tag != null && !tag.isBlank()) {
            conversation.getTags().add(tag);
            conversationRepository.save(conversation);
        }
    }

    private void executeClose(Conversation conversation) {
        conversation.setStatus(Conversation.ConversationStatus.CLOSED);
        conversationRepository.save(conversation);
    }

    private void executeSendTemplate(AutomationRule rule, Conversation conversation) {
        String templateName = (String) rule.getActionConfig().get("template_name");
        String language = (String) rule.getActionConfig().getOrDefault("language", "en");
        if (templateName == null) return;

        bspClient.sendTemplateMessage(
                SendTemplateRequest.builder()
                        .phoneNumberId(conversation.getWhatsAppNumberId())
                        .recipientPhone(conversation.getCustomer().getPhoneNumber())
                        .templateName(templateName)
                        .languageCode(language)
                        .build());
    }

    // ── Mapper ────────────────────────────────────────────────

    private AutomationRuleResponse toResponse(AutomationRule rule) {
        return AutomationRuleResponse.builder()
                .id(rule.getId())
                .name(rule.getName())
                .description(rule.getDescription())
                .triggerType(rule.getTriggerType())
                .triggerConfig(rule.getTriggerConfig())
                .actionType(rule.getActionType())
                .actionConfig(rule.getActionConfig())
                .priority(rule.getPriority())
                .active(rule.isActive())
                .createdAt(rule.getCreatedAt())
                .updatedAt(rule.getUpdatedAt())
                .build();
    }
}
