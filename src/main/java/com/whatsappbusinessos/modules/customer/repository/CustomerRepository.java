package com.whatsappbusinessos.modules.customer.repository;

import com.whatsappbusinessos.modules.customer.entity.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    Optional<Customer> findByOrganisationIdAndPhoneNumber(UUID organisationId, String phoneNumber);

    boolean existsByOrganisationIdAndPhoneNumber(UUID organisationId, String phoneNumber);

    Page<Customer> findAllByOrganisationId(UUID organisationId, Pageable pageable);

    @Query("""
            SELECT c FROM Customer c
            WHERE c.organisationId = :orgId
            AND (
                LOWER(c.fullName) LIKE LOWER(CONCAT('%', :query, '%'))
                OR c.phoneNumber LIKE CONCAT('%', :query, '%')
                OR LOWER(c.email) LIKE LOWER(CONCAT('%', :query, '%'))
            )
            """)
    Page<Customer> searchByOrganisation(@Param("orgId") UUID organisationId,
                                        @Param("query") String query,
                                        Pageable pageable);

    /**
     * Find customers by label using a native PostgreSQL query.
     *
     * JPQL's MEMBER OF does not work with @JdbcTypeCode(SqlTypes.ARRAY) text[] columns
     * because Hibernate 6 does not recognise them as JPA plural paths.
     * The native = ANY(:label) array operator is the correct PostgreSQL equivalent.
     *
     * countQuery is required when using native queries with Pageable.
     */
    @Query(
            value = """
            SELECT * FROM customers
            WHERE organisation_id = :orgId
            AND :label = ANY(labels)
            """,
            countQuery = """
            SELECT COUNT(*) FROM customers
            WHERE organisation_id = :orgId
            AND :label = ANY(labels)
            """,
            nativeQuery = true
    )
    Page<Customer> findByLabel(@Param("orgId") UUID organisationId,
                               @Param("label") String label,
                               Pageable pageable);

    @Query("""
            SELECT c FROM Customer c
            WHERE c.organisationId = :orgId
            AND c.lastInteractionAt < :before
            AND c.optOut = false
            """)
    Page<Customer> findInactiveCustomers(@Param("orgId") UUID organisationId,
                                         @Param("before") Instant before,
                                         Pageable pageable);

    long countByOrganisationId(UUID organisationId);

    @Modifying
    @Query("UPDATE Customer c SET c.optOut = true WHERE c.id = :customerId")
    void markOptOut(@Param("customerId") UUID customerId);
}