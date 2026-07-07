package com.whatsappbusinessos.common.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.UUID;

/**
 * Base entity providing:
 * - UUID primary key
 * - organisation_id for multi-tenant Row-Level Security
 * - JPA auditing fields (createdAt, updatedAt, createdBy, updatedBy)
 *
 * Uses @SuperBuilder so that all child entity builders
 * automatically expose organisationId() and id() as builder methods.
 *
 * All domain entities must extend this class to participate in tenant isolation.
 */
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    /**
     * Multi-tenancy anchor — every row is scoped to an organisation.
     * PostgreSQL RLS policy enforces isolation at the database level.
     */
    @Column(name = "organisation_id", nullable = false, updatable = false)
    private UUID organisationId;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @CreatedBy
    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @LastModifiedBy
    @Column(name = "updated_by")
    private UUID updatedBy;
}
