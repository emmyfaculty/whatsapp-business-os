package com.whatsappbusinessos.modules.inbox.entity;

import com.whatsappbusinessos.common.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;

import java.util.UUID;

/**
 * Individual WhatsApp message within a Conversation.
 *
 * Immutable once created — messages are never edited or deleted
 * (audit integrity and WhatsApp message history accuracy).
 *
 * Media content is stored as a URL to AWS S3/DigitalOcean Spaces.
 * The waMessageId is used for:
 *   - De-duplication of webhook retries
 *   - Delivery/read status updates
 *   - Threading (reply-to context)
 */
@Entity
@Table(
        name = "messages",
        indexes = {
                @Index(name = "idx_messages_conversation", columnList = "conversation_id, created_at DESC"),
                @Index(name = "idx_messages_wa_id", columnList = "wa_message_id", unique = true),
                @Index(name = "idx_messages_org_search", columnList = "organisation_id"),
        }
)
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class Message extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "conversation_id", nullable = false, updatable = false)
    private Conversation conversation;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 10, updatable = false)
    private Direction direction;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    @Column(name = "media_url")
    private String mediaUrl;

    @Column(name = "media_type", length = 20)
    private String mediaType;             // IMAGE, VIDEO, DOCUMENT, AUDIO

    @Column(name = "media_filename")
    private String mediaFilename;

    @Enumerated(EnumType.STRING)
    @Column(name = "message_type", nullable = false, length = 20)
    @Builder.Default
    private MessageType messageType = MessageType.TEXT;

    @Column(name = "wa_message_id", length = 256)
    private String waMessageId;           // WhatsApp's own message ID (for dedup + status tracking)

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_status", length = 15)
    @Builder.Default
    private DeliveryStatus deliveryStatus = DeliveryStatus.PENDING;

    @Column(name = "sent_by_agent_id")
    private UUID sentByAgentId;           // Null for inbound or automated messages

    @Column(name = "is_automated", nullable = false)
    @Builder.Default
    private boolean automated = false;    // True if sent by automation engine

    @Column(name = "reply_to_wa_message_id")
    private String replyToWaMessageId;    // Thread context

    public enum Direction {
        INBOUND,    // Customer → Business
        OUTBOUND    // Business → Customer
    }

    public enum MessageType {
        TEXT,
        IMAGE,
        VIDEO,
        DOCUMENT,
        AUDIO,
        STICKER,
        INTERACTIVE_LIST,
        INTERACTIVE_BUTTON,
        TEMPLATE,
        SYSTEM_NOTE   // Internal note (never sent to customer)
    }

    public enum DeliveryStatus {
        PENDING,
        SENT,
        DELIVERED,
        READ,
        FAILED
    }
}
