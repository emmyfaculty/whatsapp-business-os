package com.whatsappbusinessos.modules.inbox.repository;

import com.whatsappbusinessos.modules.inbox.dto.InboxDtos.ConversationFilter;
import com.whatsappbusinessos.modules.inbox.entity.Conversation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ConversationRepository extends JpaRepository<Conversation, UUID>,
        ConversationRepositoryCustom {

    Optional<Conversation> findByIdAndOrganisationId(UUID id, UUID organisationId);

    @Query("""
            SELECT c FROM Conversation c
            WHERE c.organisationId = :orgId
            AND c.status IN ('OPEN', 'IN_PROGRESS', 'PENDING')
            AND c.assignedAgentId IS NULL
            ORDER BY c.createdAt ASC
            """)
    Page<Conversation> findUnassigned(@Param("orgId") UUID organisationId, Pageable pageable);

    @Query("""
            SELECT c FROM Conversation c
            WHERE c.organisationId = :orgId
            AND c.assignedAgentId = :agentId
            AND c.status IN ('OPEN', 'IN_PROGRESS', 'PENDING')
            ORDER BY c.lastMessageAt DESC
            """)
    Page<Conversation> findByAgent(@Param("orgId") UUID organisationId,
                                    @Param("agentId") UUID agentId,
                                    Pageable pageable);

    @Query("""
            SELECT c FROM Conversation c
            WHERE c.organisationId = :orgId
            AND c.slaBreachAt IS NOT NULL
            AND c.slaBreachAt < :now
            AND c.status IN ('OPEN', 'IN_PROGRESS', 'PENDING')
            """)
    Page<Conversation> findSlaBreached(@Param("orgId") UUID organisationId,
                                        @Param("now") Instant now,
                                        Pageable pageable);

    long countByOrganisationIdAndStatus(UUID organisationId,
                                        Conversation.ConversationStatus status);

    long countByOrganisationIdAndAssignedAgentId(UUID organisationId, UUID agentId);
}
