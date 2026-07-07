package com.whatsappbusinessos.modules.inbox.service;

import com.whatsappbusinessos.common.exception.WbosExceptions.*;
import com.whatsappbusinessos.common.response.PagedResponse;
import com.whatsappbusinessos.modules.auth.repository.UserRepository;
import com.whatsappbusinessos.modules.inbox.dto.InboxDtos.*;
import com.whatsappbusinessos.modules.inbox.entity.Conversation;
import com.whatsappbusinessos.modules.inbox.entity.Conversation.ConversationStatus;
import com.whatsappbusinessos.modules.inbox.entity.Message;
import com.whatsappbusinessos.modules.inbox.repository.ConversationRepository;
import com.whatsappbusinessos.modules.inbox.repository.MessageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Inbox service — manages the full conversation lifecycle.
 *
 * Key responsibilities:
 * - Conversation creation (triggered by inbound webhook)
 * - Agent assignment / reassignment
 * - Status transitions (OPEN → IN_PROGRESS → RESOLVED → CLOSED)
 * - Internal note management
 * - Real-time updates via Spring ApplicationEvents → WebSocket
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InboxService {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    // ── Conversation listing ──────────────────────────────────

    public PagedResponse<ConversationSummary> listConversations(UUID organisationId,
                                                                 ConversationFilter filter,
                                                                 Pageable pageable) {
        return PagedResponse.of(
                conversationRepository.findWithFilters(organisationId, filter, pageable)
                        .map(this::toSummary)
        );
    }

    public ConversationDetail getConversation(UUID organisationId, UUID conversationId) {
        Conversation conversation = findConversation(organisationId, conversationId);
        List<Message> messages = messageRepository.findByConversationOrderByCreatedAtAsc(conversation);
        return toDetail(conversation, messages);
    }

    // ── Assignment ────────────────────────────────────────────

    @Transactional
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN', 'SUPERVISOR')")
    public ConversationSummary assignConversation(UUID organisationId, UUID conversationId,
                                                  AssignRequest request) {
        Conversation conversation = findConversation(organisationId, conversationId);

        if (request.getAgentId() != null) {
            // Validate the agent belongs to this org
            userRepository.findById(request.getAgentId())
                    .filter(u -> u.getOrganisationId().equals(organisationId))
                    .orElseThrow(() -> new ResourceNotFoundException("Agent", request.getAgentId()));
        }

        UUID previousAgentId = conversation.getAssignedAgentId();
        conversation.setAssignedAgentId(request.getAgentId());
        conversation.setStatus(ConversationStatus.IN_PROGRESS);
        conversation = conversationRepository.save(conversation);

        log.info("Conversation {} assigned to agent {} (was: {})",
                conversationId, request.getAgentId(), previousAgentId);

        // TODO: publish ConversationAssignedEvent → NotificationService + AuditService
        return toSummary(conversation);
    }

    // ── Status transitions ────────────────────────────────────

    @Transactional
    public ConversationSummary updateStatus(UUID organisationId, UUID conversationId,
                                             StatusUpdateRequest request, UUID agentId) {
        Conversation conversation = findConversation(organisationId, conversationId);
        ConversationStatus newStatus = parseStatus(request.getStatus());

        validateStatusTransition(conversation.getStatus(), newStatus);
        conversation.setStatus(newStatus);

        if (newStatus == ConversationStatus.RESOLVED || newStatus == ConversationStatus.CLOSED) {
            conversation.markResolved(agentId);
        }

        conversation = conversationRepository.save(conversation);
        log.info("Conversation {} status: {} → {}", conversationId,
                conversation.getStatus(), newStatus);

        // TODO: publish ConversationStatusChangedEvent
        return toSummary(conversation);
    }

    // ── Internal notes ────────────────────────────────────────

    @Transactional
    public NoteResponse addNote(UUID organisationId, UUID conversationId,
                                 AddNoteRequest request, UUID agentId) {
        Conversation conversation = findConversation(organisationId, conversationId);

        // Notes are stored as SYSTEM_NOTE messages — never sent to WhatsApp
        Message note = Message.builder()
                .conversation(conversation)
                .direction(Message.Direction.OUTBOUND)
                .content(request.getContent())
                .messageType(Message.MessageType.SYSTEM_NOTE)
                .sentByAgentId(agentId)
                .automated(false)
                .organisationId(organisationId)
                .build();

        note = messageRepository.save(note);

        // TODO: notify @mentioned agents
        return NoteResponse.builder()
                .id(note.getId())
                .content(note.getContent())
                .agentId(agentId)
                .createdAt(note.getCreatedAt())
                .build();
    }

    // ── Tag management ────────────────────────────────────────

    @Transactional
    public ConversationSummary updateTags(UUID organisationId, UUID conversationId,
                                           UpdateTagsRequest request) {
        Conversation conversation = findConversation(organisationId, conversationId);
        conversation.setTags(request.getTags());
        return toSummary(conversationRepository.save(conversation));
    }

    // ── Private helpers ───────────────────────────────────────

    private Conversation findConversation(UUID organisationId, UUID conversationId) {
        return conversationRepository.findByIdAndOrganisationId(conversationId, organisationId)
                .orElseThrow(() -> new ResourceNotFoundException("Conversation", conversationId));
    }

    private void validateStatusTransition(ConversationStatus from, ConversationStatus to) {
        // Allow any meaningful forward transition; prevent nonsensical ones
        if (from == ConversationStatus.CLOSED && to == ConversationStatus.CLOSED) {
            throw new BusinessRuleException("Conversation is already closed.");
        }
    }

    private ConversationStatus parseStatus(String status) {
        try {
            return ConversationStatus.valueOf(status.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("Invalid conversation status: " + status);
        }
    }

    private ConversationSummary toSummary(Conversation c) {
        return ConversationSummary.builder()
                .id(c.getId())
                .customerId(c.getCustomer().getId())
                .customerName(c.getCustomer().getDisplayName())
                .customerPhone(c.getCustomer().getPhoneNumber())
                .assignedAgentId(c.getAssignedAgentId())
                .status(c.getStatus().name())
                .channel(c.getChannel().name())
                .tags(c.getTags())
                .lastMessageAt(c.getLastMessageAt())
                .lastMessagePreview(c.getLastMessagePreview())
                .unreadCount(c.getUnreadCount())
                .slaBreached(c.isSlaBreached())
                .slaBreachAt(c.getSlaBreachAt())
                .createdAt(c.getCreatedAt())
                .build();
    }

    private ConversationDetail toDetail(Conversation c, List<Message> messages) {
        return ConversationDetail.builder()
                .summary(toSummary(c))
                .messages(messages.stream().map(this::toMessageResponse).toList())
                .build();
    }

    private MessageResponse toMessageResponse(Message m) {
        return MessageResponse.builder()
                .id(m.getId())
                .direction(m.getDirection().name())
                .content(m.getContent())
                .mediaUrl(m.getMediaUrl())
                .mediaType(m.getMediaType())
                .messageType(m.getMessageType().name())
                .deliveryStatus(m.getDeliveryStatus().name())
                .sentByAgentId(m.getSentByAgentId())
                .automated(m.isAutomated())
                .waMessageId(m.getWaMessageId())
                .createdAt(m.getCreatedAt())
                .build();
    }
}
