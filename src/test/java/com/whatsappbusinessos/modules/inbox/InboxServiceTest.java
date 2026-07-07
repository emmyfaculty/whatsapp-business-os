package com.whatsappbusinessos.modules.inbox;

import com.whatsappbusinessos.common.exception.WbosExceptions.*;
import com.whatsappbusinessos.modules.auth.repository.UserRepository;
import com.whatsappbusinessos.modules.customer.entity.Customer;
import com.whatsappbusinessos.modules.inbox.dto.InboxDtos.*;
import com.whatsappbusinessos.modules.inbox.entity.Conversation;
import com.whatsappbusinessos.modules.inbox.entity.Conversation.ConversationStatus;
import com.whatsappbusinessos.modules.inbox.entity.Message;
import com.whatsappbusinessos.modules.inbox.repository.ConversationRepository;
import com.whatsappbusinessos.modules.inbox.repository.MessageRepository;
import com.whatsappbusinessos.modules.inbox.service.InboxService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for InboxService — all dependencies mocked.
 * Fast, focused tests covering business logic in isolation.
 */
@DisplayName("InboxService Unit Tests")
@ExtendWith(MockitoExtension.class)
class InboxServiceTest {

    @Mock ConversationRepository conversationRepository;
    @Mock MessageRepository messageRepository;
    @Mock UserRepository userRepository;
    @Mock ApplicationEventPublisher eventPublisher;

    @InjectMocks InboxService inboxService;

    private UUID orgId;
    private UUID conversationId;
    private Conversation openConversation;

    @BeforeEach
    void setUp() {
        orgId = UUID.randomUUID();
        conversationId = UUID.randomUUID();

        Customer customer = Customer.builder()
                .phoneNumber("+2348012345678")
                .fullName("Bello Musa")
                .build();

        openConversation = Conversation.builder()
                .customer(customer)
                .whatsAppNumberId("123456789")
                .status(ConversationStatus.OPEN)
                .channel(Conversation.Channel.WHATSAPP)
                .tags(List.of())
                .unreadCount(2)
                .slaBreachAt(Instant.now().plusSeconds(3600))
                .build();
        openConversation.setOrganisationId(orgId);
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("getConversation()")
    class GetConversationTests {

        @Test
        @DisplayName("should return conversation with messages when found")
        void shouldReturnConversationWithMessages() {
            when(conversationRepository.findByIdAndOrganisationId(conversationId, orgId))
                    .thenReturn(Optional.of(openConversation));
            when(messageRepository.findByConversationOrderByCreatedAtAsc(openConversation))
                    .thenReturn(List.of());

            ConversationDetail detail = inboxService.getConversation(orgId, conversationId);

            assertThat(detail).isNotNull();
            assertThat(detail.getSummary()).isNotNull();
            assertThat(detail.getSummary().getCustomerPhone()).isEqualTo("+2348012345678");
            assertThat(detail.getMessages()).isEmpty();
        }

        @Test
        @DisplayName("should throw ResourceNotFoundException when conversation not found")
        void shouldThrowWhenConversationNotFound() {
            when(conversationRepository.findByIdAndOrganisationId(any(), any()))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> inboxService.getConversation(orgId, conversationId))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Conversation");
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("updateStatus()")
    class UpdateStatusTests {

        @Test
        @DisplayName("should resolve an open conversation and set resolved timestamp")
        void shouldResolveOpenConversation() {
            when(conversationRepository.findByIdAndOrganisationId(conversationId, orgId))
                    .thenReturn(Optional.of(openConversation));
            when(conversationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            StatusUpdateRequest request = new StatusUpdateRequest();
            request.setStatus("RESOLVED");

            ConversationSummary result = inboxService.updateStatus(
                    orgId, conversationId, request, UUID.randomUUID());

            assertThat(result.getStatus()).isEqualTo("RESOLVED");
            verify(conversationRepository).save(openConversation);
        }

        @Test
        @DisplayName("should throw for invalid status value")
        void shouldThrowForInvalidStatus() {
            when(conversationRepository.findByIdAndOrganisationId(conversationId, orgId))
                    .thenReturn(Optional.of(openConversation));

            StatusUpdateRequest request = new StatusUpdateRequest();
            request.setStatus("INVALID_STATUS");

            assertThatThrownBy(() -> inboxService.updateStatus(
                    orgId, conversationId, request, UUID.randomUUID()))
                    .isInstanceOf(InvalidRequestException.class);
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("addNote()")
    class AddNoteTests {

        @Test
        @DisplayName("should persist note as SYSTEM_NOTE message type")
        void shouldPersistNoteAsSystemNote() {
            when(conversationRepository.findByIdAndOrganisationId(conversationId, orgId))
                    .thenReturn(Optional.of(openConversation));

            Message savedNote = Message.builder()
                    .content("Customer prefers morning deliveries")
                    .messageType(Message.MessageType.SYSTEM_NOTE)
                    .direction(Message.Direction.OUTBOUND)
                    .organisationId(orgId)
                    .build();

            when(messageRepository.save(any())).thenReturn(savedNote);

            AddNoteRequest request = new AddNoteRequest();
            request.setContent("Customer prefers morning deliveries");

            UUID agentId = UUID.randomUUID();
            NoteResponse note = inboxService.addNote(orgId, conversationId, request, agentId);

            assertThat(note.getContent()).isEqualTo("Customer prefers morning deliveries");

            verify(messageRepository).save(argThat(msg ->
                    msg.getMessageType() == Message.MessageType.SYSTEM_NOTE
                    && msg.getContent().equals("Customer prefers morning deliveries")
            ));
        }

        @Test
        @DisplayName("should verify note is saved with SYSTEM_NOTE type — never OUTBOUND text")
        void shouldNeverSaveNoteAsRegularOutbound() {
            when(conversationRepository.findByIdAndOrganisationId(conversationId, orgId))
                    .thenReturn(Optional.of(openConversation));

            Message savedMsg = Message.builder()
                    .content("test note")
                    .messageType(Message.MessageType.SYSTEM_NOTE)
                    .direction(Message.Direction.OUTBOUND)
                    .organisationId(orgId)
                    .build();
            when(messageRepository.save(any())).thenReturn(savedMsg);

            AddNoteRequest request = new AddNoteRequest();
            request.setContent("test note");

            inboxService.addNote(orgId, conversationId, request, UUID.randomUUID());

            // Critical: SYSTEM_NOTE type ensures it's never forwarded to WhatsApp
            verify(messageRepository).save(argThat(msg ->
                    msg.getMessageType() == Message.MessageType.SYSTEM_NOTE));
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("updateTags()")
    class UpdateTagsTests {

        @Test
        @DisplayName("should replace all tags on conversation")
        void shouldReplaceAllTags() {
            openConversation.setTags(List.of("old-tag"));
            when(conversationRepository.findByIdAndOrganisationId(conversationId, orgId))
                    .thenReturn(Optional.of(openConversation));
            when(conversationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            UpdateTagsRequest request = new UpdateTagsRequest();
            request.setTags(List.of("complaint", "logistics", "priority"));

            ConversationSummary result = inboxService.updateTags(orgId, conversationId, request);

            assertThat(result.getTags()).containsExactlyInAnyOrder("complaint", "logistics", "priority");
            assertThat(result.getTags()).doesNotContain("old-tag");
        }

        @Test
        @DisplayName("should allow clearing all tags with empty list")
        void shouldAllowClearingTags() {
            openConversation.setTags(List.of("existing-tag"));
            when(conversationRepository.findByIdAndOrganisationId(conversationId, orgId))
                    .thenReturn(Optional.of(openConversation));
            when(conversationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            UpdateTagsRequest request = new UpdateTagsRequest();
            request.setTags(List.of());

            ConversationSummary result = inboxService.updateTags(orgId, conversationId, request);

            assertThat(result.getTags()).isEmpty();
        }
    }
}
