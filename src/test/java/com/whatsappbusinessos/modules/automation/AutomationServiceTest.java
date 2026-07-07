package com.whatsappbusinessos.modules.automation;

import com.whatsappbusinessos.modules.automation.entity.AutomationRule;
import com.whatsappbusinessos.modules.automation.repository.AutomationRuleRepository;
import com.whatsappbusinessos.modules.automation.service.AutomationService;
import com.whatsappbusinessos.modules.customer.entity.Customer;
import com.whatsappbusinessos.modules.inbox.entity.Conversation;
import com.whatsappbusinessos.modules.inbox.entity.Message;
import com.whatsappbusinessos.modules.inbox.repository.ConversationRepository;
import com.whatsappbusinessos.modules.inbox.repository.MessageRepository;
import com.whatsappbusinessos.modules.whatsapp.client.WhatsAppBspClient;
import com.whatsappbusinessos.modules.whatsapp.dto.WhatsAppDtos.SendMessageResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("AutomationService Unit Tests")
@ExtendWith(MockitoExtension.class)
class AutomationServiceTest {

    @Mock AutomationRuleRepository ruleRepository;
    @Mock ConversationRepository conversationRepository;
    @Mock MessageRepository messageRepository;
    @Mock WhatsAppBspClient bspClient;

    @InjectMocks AutomationService automationService;

    private UUID organisationId;
    private Conversation conversation;

    @BeforeEach
    void setUp() {
        organisationId = UUID.randomUUID();

        Customer customer = Customer.builder()
                .phoneNumber("+2348099887766")
                .fullName("Test Customer")
                .build();

        conversation = Conversation.builder()
                .customer(customer)
                .whatsAppNumberId("987654321")
                .status(Conversation.ConversationStatus.OPEN)
                .channel(Conversation.Channel.WHATSAPP)
                .tags(new java.util.ArrayList<>())
                .unreadCount(1)
                .build();
        conversation.setOrganisationId(organisationId);
    }

    @Nested
    @DisplayName("evaluateForInboundMessage()")
    class EvaluateTests {

        @Test
        @DisplayName("should fire FIRST_MESSAGE rule on first contact")
        void shouldFireFirstMessageRule() {
            AutomationRule welcomeRule = buildRule(
                    AutomationRule.TriggerType.FIRST_MESSAGE,
                    AutomationRule.ActionType.SEND_MESSAGE,
                    Map.of("message", "Welcome to our service! How can we help?"),
                    1
            );

            when(ruleRepository.findByOrganisationIdAndActiveTrueOrderByPriorityAsc(organisationId))
                    .thenReturn(List.of(welcomeRule));
            when(bspClient.sendTextMessage(any())).thenReturn(
                    SendMessageResponse.builder()
                            .bspMessageId("mock-id")
                            .waMessageId("wamid.123")
                            .status("sent")
                            .build());
            when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(conversationRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            Message inboundMsg = Message.builder()
                    .content("Hello, I need help with my order")
                    .direction(Message.Direction.INBOUND)
                    .build();

            automationService.evaluateForInboundMessage(organisationId, conversation, inboundMsg, true);

            verify(bspClient).sendTextMessage(argThat(req ->
                    req.getMessage().equals("Welcome to our service! How can we help?")));
            verify(messageRepository).save(argThat(msg -> msg.isAutomated()));
        }

        @Test
        @DisplayName("should NOT fire FIRST_MESSAGE rule on subsequent messages")
        void shouldNotFireFirstMessageRuleOnSubsequentMessages() {
            AutomationRule welcomeRule = buildRule(
                    AutomationRule.TriggerType.FIRST_MESSAGE,
                    AutomationRule.ActionType.SEND_MESSAGE,
                    Map.of("message", "Welcome!"),
                    1
            );

            when(ruleRepository.findByOrganisationIdAndActiveTrueOrderByPriorityAsc(organisationId))
                    .thenReturn(List.of(welcomeRule));

            Message inboundMsg = Message.builder()
                    .content("Follow-up message")
                    .direction(Message.Direction.INBOUND)
                    .build();

            // isFirstMessage = false
            automationService.evaluateForInboundMessage(organisationId, conversation, inboundMsg, false);

            verify(bspClient, never()).sendTextMessage(any());
        }

        @Test
        @DisplayName("should match keyword rule and fire action")
        void shouldMatchKeywordRule() {
            AutomationRule keywordRule = buildRule(
                    AutomationRule.TriggerType.KEYWORD,
                    AutomationRule.ActionType.ADD_TAG,
                    Map.of("tag", "order-inquiry"),
                    10
            );
            keywordRule.setTriggerConfig(Map.of("keywords", List.of("order", "track"), "fuzzy", true));

            when(ruleRepository.findByOrganisationIdAndActiveTrueOrderByPriorityAsc(organisationId))
                    .thenReturn(List.of(keywordRule));
            when(conversationRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            Message inboundMsg = Message.builder()
                    .content("Where is my order? I want to track it")
                    .direction(Message.Direction.INBOUND)
                    .build();

            automationService.evaluateForInboundMessage(organisationId, conversation, inboundMsg, false);

            verify(conversationRepository).save(argThat(c ->
                    c.getTags().contains("order-inquiry")));
        }

        @Test
        @DisplayName("should only fire highest priority rule when multiple match")
        void shouldFireOnlyHighestPriorityRule() {
            AutomationRule highPriority = buildRule(
                    AutomationRule.TriggerType.FIRST_MESSAGE,
                    AutomationRule.ActionType.SEND_MESSAGE,
                    Map.of("message", "High priority welcome"),
                    1  // priority 1 = highest
            );
            AutomationRule lowPriority = buildRule(
                    AutomationRule.TriggerType.FIRST_MESSAGE,
                    AutomationRule.ActionType.SEND_MESSAGE,
                    Map.of("message", "Low priority welcome"),
                    99
            );

            when(ruleRepository.findByOrganisationIdAndActiveTrueOrderByPriorityAsc(organisationId))
                    .thenReturn(List.of(highPriority, lowPriority)); // sorted by priority
            when(bspClient.sendTextMessage(any())).thenReturn(
                    SendMessageResponse.builder().status("sent").bspMessageId("id").waMessageId("wamid").build());
            when(messageRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(conversationRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            Message inbound = Message.builder().content("Hi").direction(Message.Direction.INBOUND).build();
            automationService.evaluateForInboundMessage(organisationId, conversation, inbound, true);

            // Only ONE sendTextMessage call — the higher priority rule
            verify(bspClient, times(1)).sendTextMessage(argThat(req ->
                    req.getMessage().equals("High priority welcome")));
        }
    }

    // ── Helpers ───────────────────────────────────────────────

    private AutomationRule buildRule(AutomationRule.TriggerType trigger,
                                      AutomationRule.ActionType action,
                                      Map<String, Object> actionConfig,
                                      int priority) {
        AutomationRule rule = AutomationRule.builder()
                .name("Test Rule")
                .triggerType(trigger)
                .triggerConfig(Map.of())
                .actionType(action)
                .actionConfig(actionConfig)
                .priority(priority)
                .active(true)
                .build();
        rule.setOrganisationId(organisationId);
        return rule;
    }
}
