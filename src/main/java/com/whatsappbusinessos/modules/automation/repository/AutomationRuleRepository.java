package com.whatsappbusinessos.modules.automation.repository;

import com.whatsappbusinessos.modules.automation.entity.AutomationRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AutomationRuleRepository extends JpaRepository<AutomationRule, UUID> {

    List<AutomationRule> findByOrganisationIdAndActiveTrueOrderByPriorityAsc(UUID organisationId);

    List<AutomationRule> findByOrganisationIdAndTriggerTypeAndActiveTrueOrderByPriorityAsc(
            UUID organisationId, AutomationRule.TriggerType triggerType);

    long countByOrganisationId(UUID organisationId);

    boolean existsByOrganisationIdAndNameIgnoreCase(UUID organisationId, String name);
}
