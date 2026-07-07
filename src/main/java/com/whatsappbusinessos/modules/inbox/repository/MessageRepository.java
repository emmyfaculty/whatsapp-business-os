package com.whatsappbusinessos.modules.inbox.repository;

import com.whatsappbusinessos.modules.inbox.entity.Conversation;
import com.whatsappbusinessos.modules.inbox.entity.Message;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface MessageRepository extends JpaRepository<Message, UUID> {

    List<Message> findByConversationOrderByCreatedAtAsc(Conversation conversation);

    Optional<Message> findByWaMessageId(String waMessageId);

    boolean existsByWaMessageId(String waMessageId);

    @Modifying
    @Query("UPDATE Message m SET m.deliveryStatus = :status WHERE m.waMessageId = :waMessageId")
    int updateDeliveryStatus(@Param("waMessageId") String waMessageId,
                             @Param("status") Message.DeliveryStatus status);

    /**
     * Full-text search across message content using PostgreSQL's tsvector/tsquery operators.
     *
     * Must be a native query — JPQL/HQL does not support:
     *   - The @@ match operator
     *   - TO_TSVECTOR() / PLAINTO_TSQUERY() functions
     *
     * The GIN index on messages(content) defined in V1 migration makes this efficient.
     * Results are capped at 100 to prevent unbounded result sets.
     */
    @Query(
            value = """
            SELECT * FROM messages
            WHERE organisation_id = :orgId
              AND message_type != 'SYSTEM_NOTE'
              AND TO_TSVECTOR('english', COALESCE(content, ''))
                  @@ PLAINTO_TSQUERY('english', :query)
            ORDER BY created_at DESC
            LIMIT 100
            """,
            nativeQuery = true
    )
    List<Message> fullTextSearch(@Param("orgId") UUID organisationId,
                                 @Param("query") String query);

    long countByConversationAndDirection(Conversation conversation,
                                         Message.Direction direction);
}