package com.whatsappbusinessos.modules.inbox.repository;

import com.whatsappbusinessos.modules.inbox.dto.InboxDtos.ConversationFilter;
import com.whatsappbusinessos.modules.inbox.entity.Conversation;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Dynamic conversation filtering using JPA Criteria API.
 *
 * This avoids the N+1 problem and ugly string-concatenated JPQL.
 * Filters are applied only when present — null filter fields are ignored.
 */
@Repository
public class ConversationRepositoryImpl implements ConversationRepositoryCustom {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public Page<Conversation> findWithFilters(UUID organisationId,
                                               ConversationFilter filter,
                                               Pageable pageable) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();

        // ── Count query (for pagination total) ────────────────
        CriteriaQuery<Long> countQuery = cb.createQuery(Long.class);
        Root<Conversation> countRoot = countQuery.from(Conversation.class);
        countQuery.select(cb.count(countRoot));
        countQuery.where(buildPredicates(cb, countRoot, organisationId, filter));
        long total = entityManager.createQuery(countQuery).getSingleResult();

        // ── Data query ────────────────────────────────────────
        CriteriaQuery<Conversation> dataQuery = cb.createQuery(Conversation.class);
        Root<Conversation> root = dataQuery.from(Conversation.class);
        root.fetch("customer", JoinType.LEFT);  // Avoid N+1 on customer name display

        dataQuery.where(buildPredicates(cb, root, organisationId, filter));
        dataQuery.orderBy(cb.desc(root.get("lastMessageAt")));

        List<Conversation> results = entityManager.createQuery(dataQuery)
                .setFirstResult((int) pageable.getOffset())
                .setMaxResults(pageable.getPageSize())
                .getResultList();

        return new PageImpl<>(results, pageable, total);
    }

    private Predicate[] buildPredicates(CriteriaBuilder cb, Root<Conversation> root,
                                         UUID organisationId, ConversationFilter filter) {
        List<Predicate> predicates = new ArrayList<>();

        // Always filter by organisation (RLS safety net at application layer)
        predicates.add(cb.equal(root.get("organisationId"), organisationId));

        if (filter == null) {
            return predicates.toArray(new Predicate[0]);
        }

        // Status filter
        if (filter.getStatus() != null && !filter.getStatus().isBlank()) {
            try {
                Conversation.ConversationStatus status =
                        Conversation.ConversationStatus.valueOf(filter.getStatus().toUpperCase());
                predicates.add(cb.equal(root.get("status"), status));
            } catch (IllegalArgumentException ignored) {}
        }

        // Agent filter
        if (filter.getAssignedAgentId() != null) {
            predicates.add(cb.equal(root.get("assignedAgentId"), filter.getAssignedAgentId()));
        }

        // Channel filter
        if (filter.getChannel() != null && !filter.getChannel().isBlank()) {
            try {
                Conversation.Channel channel =
                        Conversation.Channel.valueOf(filter.getChannel().toUpperCase());
                predicates.add(cb.equal(root.get("channel"), channel));
            } catch (IllegalArgumentException ignored) {}
        }

        // SLA breached filter
        if (Boolean.TRUE.equals(filter.getSlaBreached())) {
            predicates.add(cb.lessThan(root.get("slaBreachAt"), Instant.now()));
        }

        // Date range filter
        if (filter.getFromDate() != null) {
            predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), filter.getFromDate()));
        }
        if (filter.getToDate() != null) {
            predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), filter.getToDate()));
        }

        return predicates.toArray(new Predicate[0]);
    }
}
