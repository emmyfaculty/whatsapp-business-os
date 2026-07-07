package com.whatsappbusinessos.modules.inbox.service;

import com.whatsappbusinessos.common.exception.WbosExceptions.*;
import com.whatsappbusinessos.config.AppProperties;
import com.whatsappbusinessos.modules.customer.entity.Customer;
import com.whatsappbusinessos.modules.customer.repository.CustomerRepository;
import com.whatsappbusinessos.modules.inbox.dto.InboxDtos.*;
import com.whatsappbusinessos.modules.inbox.entity.Conversation;
import com.whatsappbusinessos.modules.inbox.entity.Message;
import com.whatsappbusinessos.modules.inbox.repository.ConversationRepository;
import com.whatsappbusinessos.modules.inbox.repository.MessageRepository;
import com.whatsappbusinessos.modules.organisation.repository.OrganisationRepository;
import com.whatsappbusinessos.modules.whatsapp.client.WhatsAppBspClient;
import com.whatsappbusinessos.modules.whatsapp.dto.WhatsAppDtos.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * MessageService — handles both outbound sending and inbound webhook processing.
 *
 * Inbound flow:
 *   Webhook → processInboundMessage() → create/update Customer → create/update Conversation
 *   → persist Message → publish IncomingMessageReceivedEvent → AutomationEngine
 *
 * Outbound flow:
 *   Agent sends → sendTextMessage() → BSP API → persist Message with waMessageId
 *   → update Conversation.lastMessageAt → delivery status updated via webhook
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class MessageService {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final CustomerRepository customerRepository;
    private final OrganisationRepository organisationRepository;
    private final WhatsAppBspClient bspClient;
    private final ApplicationEventPublisher eventPublisher;
    private final AppProperties appProperties;

    // ── Outbound: Agent sends message ─────────────────────────

    public MessageResponse sendTextMessage(UUID organisationId, UUID conversationId,
                                            SendMessageRequest request, UUID agentId) {
        Conversation conversation = conversationRepository
                .findByIdAndOrganisationId(conversationId, organisationId)
                .orElseThrow(() -> new ResourceNotFoundException("Conversation", conversationId));

        // Send via BSP
        SendMessageResponse bspResponse = bspClient.sendTextMessage(
                SendTextRequest.builder()
                        .phoneNumberId(conversation.getWhatsAppNumberId())
                        .recipientPhone(conversation.getCustomer().getPhoneNumber())
                        .message(request.getContent())
                        .replyToMessageId(request.getReplyToWaMessageId())
                        .build()
        );

        if (!bspResponse.isSuccessful()) {
            throw new WhatsAppApiException(bspResponse.getErrorMessage());
        }

        // Persist outbound message
        Message message = Message.builder()
                .conversation(conversation)
                .direction(Message.Direction.OUTBOUND)
                .content(request.getContent())
                .messageType(Message.MessageType.TEXT)
                .waMessageId(bspResponse.getWaMessageId())
                .deliveryStatus(Message.DeliveryStatus.SENT)
                .sentByAgentId(agentId)
                .automated(false)
                .replyToWaMessageId(request.getReplyToWaMessageId())
                .organisationId(organisationId)
                .build();

        message = messageRepository.save(message);

        // Track first response time
        if (conversation.getFirstResponseAt() == null) {
            conversation.setFirstResponseAt(Instant.now());
        }

        updateConversationLastMessage(conversation, request.getContent());

        return toMessageResponse(message);
    }

    // ── Inbound: Process webhook payload ──────────────────────

    public void processInboundMessage(UUID organisationId, String phoneNumberId,
                                       IncomingMessage incomingMsg, String customerName) {
        // De-duplicate: skip if we've already processed this message
        if (incomingMsg.getId() != null && messageRepository.existsByWaMessageId(incomingMsg.getId())) {
            log.debug("Skipping duplicate inbound message: waMessageId={}", incomingMsg.getId());
            return;
        }

        // Upsert customer
        Customer customer = customerRepository
                .findByOrganisationIdAndPhoneNumber(organisationId, incomingMsg.getFrom())
                .orElseGet(() -> createCustomer(organisationId, incomingMsg.getFrom(), customerName));

        customer.setWaProfileName(customerName);
        customer.recordInteraction();
        customerRepository.save(customer);

        // Find open conversation or create a new one
        Conversation conversation = findOrCreateConversation(organisationId, customer, phoneNumberId);

        // Reopen closed conversation when customer messages again
        if (!conversation.isOpen()) {
            conversation.reopen();
        }

        // Extract message content
        String content = extractMessageContent(incomingMsg);
        Message.MessageType messageType = detectMessageType(incomingMsg);

        // Persist inbound message
        Message message = Message.builder()
                .conversation(conversation)
                .direction(Message.Direction.INBOUND)
                .content(content)
                .messageType(messageType)
                .waMessageId(incomingMsg.getId())
                .deliveryStatus(Message.DeliveryStatus.DELIVERED)
                .automated(false)
                .organisationId(organisationId)
                .build();

        messageRepository.save(message);

        // Mark message read (sends read receipt)
        bspClient.markMessageRead(phoneNumberId, incomingMsg.getId());

        updateConversationLastMessage(conversation, content);
        conversation.setUnreadCount(conversation.getUnreadCount() + 1);
        conversationRepository.save(conversation);

        log.info("Inbound message processed: org={}, customer={}, conversation={}",
                organisationId, customer.getId(), conversation.getId());

        // TODO: publish IncomingMessageReceivedEvent → AutomationEngine + NotificationService
    }

    // ── Delivery status update ────────────────────────────────

    public void updateDeliveryStatus(String waMessageId, Message.DeliveryStatus newStatus) {
        int updated = messageRepository.updateDeliveryStatus(waMessageId, newStatus);
        if (updated == 0) {
            log.debug("Delivery status update for unknown waMessageId: {}", waMessageId);
        }
    }

    // ── Private helpers ───────────────────────────────────────

    private Customer createCustomer(UUID organisationId, String phoneNumber, String name) {
        Customer customer = Customer.builder()
                .organisationId(organisationId)
                .phoneNumber(phoneNumber)
                .waProfileName(name)
                .fullName(name)
                .build();
        return customerRepository.save(customer);
    }

    private Conversation findOrCreateConversation(UUID organisationId, Customer customer,
                                                   String phoneNumberId) {
        // Look for an open conversation with this customer
        return conversationRepository.findAll().stream()
                .filter(c -> c.getOrganisationId().equals(organisationId)
                        && c.getCustomer().getId().equals(customer.getId())
                        && c.isOpen())
                .findFirst()
                .orElseGet(() -> {
                    Conversation newConvo = Conversation.builder()
                            .customer(customer)
                            .whatsAppNumberId(phoneNumberId)
                            .status(Conversation.ConversationStatus.OPEN)
                            .channel(Conversation.Channel.WHATSAPP)
                            .slaBreachAt(Instant.now().plusSeconds(
                                    appProperties.getSla().getDefaultFirstResponseMinutes() * 60L))
                            .organisationId(organisationId)
                            .build();
                    return conversationRepository.save(newConvo);
                });
    }

    private void updateConversationLastMessage(Conversation conversation, String content) {
        conversation.setLastMessageAt(Instant.now());
        conversation.setLastMessagePreview(
                content != null && content.length() > 255
                        ? content.substring(0, 252) + "..."
                        : content);
        conversationRepository.save(conversation);
    }

    private String extractMessageContent(IncomingMessage msg) {
        return switch (msg.getType()) {
            case "text"        -> msg.getText() != null ? msg.getText().getBody() : null;
            case "image"       -> "[Image]" + captionSuffix(msg.getImage());
            case "video"       -> "[Video]" + captionSuffix(msg.getVideo());
            case "document"    -> "[Document: " + safeFilename(msg.getDocument()) + "]";
            case "audio"       -> "[Voice message]";
            case "interactive" -> extractInteractiveContent(msg.getInteractive());
            default            -> "[" + msg.getType() + "]";
        };
    }

    private String captionSuffix(IncomingMessage.MediaContent media) {
        return (media != null && media.getCaption() != null && !media.getCaption().isBlank())
                ? ": " + media.getCaption() : "";
    }

    private String safeFilename(IncomingMessage.MediaContent media) {
        return (media != null && media.getFilename() != null) ? media.getFilename() : "file";
    }

    private String extractInteractiveContent(IncomingMessage.InteractiveContent interactive) {
        if (interactive == null) return "[Interactive]";
        if ("button_reply".equals(interactive.getType()) && interactive.getButtonReply() != null) {
            return interactive.getButtonReply().getTitle();
        }
        if ("list_reply".equals(interactive.getType()) && interactive.getListReply() != null) {
            return interactive.getListReply().getTitle();
        }
        return "[Interactive]";
    }

    private Message.MessageType detectMessageType(IncomingMessage msg) {
        return switch (msg.getType()) {
            case "image"    -> Message.MessageType.IMAGE;
            case "video"    -> Message.MessageType.VIDEO;
            case "document" -> Message.MessageType.DOCUMENT;
            case "audio"    -> Message.MessageType.AUDIO;
            case "sticker"  -> Message.MessageType.STICKER;
            default         -> Message.MessageType.TEXT;
        };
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
