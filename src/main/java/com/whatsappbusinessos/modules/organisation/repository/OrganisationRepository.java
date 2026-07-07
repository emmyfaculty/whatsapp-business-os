package com.whatsappbusinessos.modules.organisation.repository;

import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrganisationRepository extends JpaRepository<Organisation, UUID> {

    boolean existsBySlug(String slug);

    Optional<Organisation> findBySlug(String slug);

    @Query(
            value = "SELECT * FROM organisations WHERE :number = ANY(whatsapp_numbers) LIMIT 1",
            nativeQuery = true
    )
    Optional<Organisation> findByWhatsAppNumber(@Param("number") String phoneNumberId);
}
