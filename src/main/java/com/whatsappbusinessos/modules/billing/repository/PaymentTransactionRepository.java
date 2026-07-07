package com.whatsappbusinessos.modules.billing.repository;

import com.whatsappbusinessos.modules.billing.entity.PaymentTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, UUID> {

    Page<PaymentTransaction> findByOrganisationIdOrderByCreatedAtDesc(
            UUID organisationId, Pageable pageable);

    Optional<PaymentTransaction> findByProviderReference(String providerReference);

    boolean existsByProviderReference(String providerReference);
}
