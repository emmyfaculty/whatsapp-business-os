package com.whatsappbusinessos.modules.billing.repository;

import com.whatsappbusinessos.modules.billing.entity.Subscription;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {

    Optional<Subscription> findByOrganisationId(UUID organisationId);

    Optional<Subscription> findByPaystackSubscriptionCode(String subscriptionCode);

    Optional<Subscription> findByPaystackCustomerId(String customerId);

    Optional<Subscription> findByFlutterwaveSubscriptionId(String subscriptionId);

    List<Subscription> findByStatusAndTrialEndsAtBefore(
            Organisation.SubscriptionStatus status, Instant threshold);

    List<Subscription> findByStatusAndGracePeriodEndsAtBefore(
            Organisation.SubscriptionStatus status, Instant threshold);

    @Modifying
    @Query("""
            UPDATE Subscription s
            SET s.status = :newStatus, s.updatedAt = :now
            WHERE s.id = :id
            """)
    int updateStatus(@Param("id") UUID id,
                     @Param("newStatus") Organisation.SubscriptionStatus newStatus,
                     @Param("now") Instant now);
}
