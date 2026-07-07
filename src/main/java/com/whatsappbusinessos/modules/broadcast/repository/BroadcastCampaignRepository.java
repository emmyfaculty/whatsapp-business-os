package com.whatsappbusinessos.modules.broadcast.repository;

import com.whatsappbusinessos.modules.broadcast.entity.BroadcastCampaign;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface BroadcastCampaignRepository extends JpaRepository<BroadcastCampaign, UUID> {

    Page<BroadcastCampaign> findByOrganisationId(UUID organisationId, Pageable pageable);

    Optional<BroadcastCampaign> findByIdAndOrganisationId(UUID id, UUID organisationId);

    @Query("""
            SELECT c FROM BroadcastCampaign c
            WHERE c.status = 'SCHEDULED'
            AND c.scheduledAt <= :now
            """)
    List<BroadcastCampaign> findDueForDelivery(@Param("now") Instant now);
}
