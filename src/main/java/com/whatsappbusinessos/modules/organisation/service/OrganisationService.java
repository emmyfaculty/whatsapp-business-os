package com.whatsappbusinessos.modules.organisation.service;

import com.whatsappbusinessos.common.exception.WbosExceptions.*;
import com.whatsappbusinessos.common.response.PagedResponse;
import com.whatsappbusinessos.modules.auth.entity.User;
import com.whatsappbusinessos.modules.auth.entity.UserRole;
import com.whatsappbusinessos.modules.auth.repository.UserRepository;
import com.whatsappbusinessos.modules.organisation.dto.OrganisationDtos.*;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import com.whatsappbusinessos.modules.organisation.repository.OrganisationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrganisationService {

    private final OrganisationRepository organisationRepository;
    private final UserRepository userRepository;

    public OrganisationResponse getOrganisation(UUID organisationId) {
        Organisation org = findOrg(organisationId);
        return toResponse(org);
    }

    @Transactional
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    public OrganisationResponse updateOrganisation(UUID organisationId, UpdateOrganisationRequest request,
                                                   UUID requestingUserId) {
        Organisation org = findOrg(organisationId);
        assertSameTenant(requestingUserId, organisationId);

        if (request.getName() != null)     org.setName(request.getName());
        if (request.getIndustry() != null) org.setIndustry(request.getIndustry());
        if (request.getTimezone() != null) org.setTimezone(request.getTimezone());
        if (request.getLogoUrl() != null)  org.setLogoUrl(request.getLogoUrl());
        if (request.getSettings() != null) org.getSettings().putAll(request.getSettings());

        return toResponse(organisationRepository.save(org));
    }

    @Transactional
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    public AgentResponse inviteAgent(UUID organisationId, InviteAgentRequest request,
                                     UUID invitedByUserId) {
        Organisation org = findOrg(organisationId);
        assertSameTenant(invitedByUserId, organisationId);

        long currentAgentCount = userRepository.countByOrganisationIdAndActiveTrue(organisationId);
        if (currentAgentCount >= org.getMaxAgents()) {
            throw new SubscriptionPlanException("max_agents (" + org.getMaxAgents() + ")");
        }

        if (userRepository.existsByEmail(request.getEmail().toLowerCase())) {
            throw new DuplicateResourceException("User", "email", request.getEmail());
        }

        UserRole role = parseRole(request.getRole());
        if (role == UserRole.OWNER || role == UserRole.SYSTEM_ADMIN) {
            throw new AccessDeniedException("Cannot invite users with OWNER or SYSTEM_ADMIN role.");
        }

        // Create user with a temp password; they'll reset via email
        User agent = User.builder()
                .email(request.getEmail().toLowerCase())
                .passwordHash("$INVITE_PENDING$") // placeholder — reset required
                .firstName(request.getFirstName())
                .lastName(request.getLastName())
                .role(role)
                .emailVerified(false)
                .active(true)
                .organisationId(organisationId)
                .build();

        agent = userRepository.save(agent);
        log.info("Agent invited: user={}, org={}, by={}", agent.getId(), organisationId, invitedByUserId);

        // TODO: publish AgentInvitedEvent → EmailService sends invite link

        return toAgentResponse(agent);
    }

    public PagedResponse<AgentResponse> listAgents(UUID organisationId, Pageable pageable) {
        return PagedResponse.of(
                userRepository.findAllByOrganisationId(organisationId, pageable)
                        .map(this::toAgentResponse)
        );
    }

    @Transactional
    @PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
    public AgentResponse updateAgent(UUID organisationId, UUID agentId,
                                     UpdateAgentRequest request, UUID requestingUserId) {
        assertSameTenant(requestingUserId, organisationId);

        User agent = userRepository.findById(agentId)
                .orElseThrow(() -> new ResourceNotFoundException("User", agentId));

        if (!agent.getOrganisationId().equals(organisationId)) {
            throw new CrossTenantAccessException();
        }

        if (request.getRole() != null) {
            UserRole newRole = parseRole(request.getRole());
            if (newRole == UserRole.OWNER || newRole == UserRole.SYSTEM_ADMIN) {
                throw new AccessDeniedException("Cannot assign OWNER or SYSTEM_ADMIN role.");
            }
            agent.setRole(newRole);
        }

        if (request.getActive() != null)           agent.setActive(request.getActive());
        if (request.getWorkingHoursStart() != null) agent.setWorkingHoursStart(request.getWorkingHoursStart());
        if (request.getWorkingHoursEnd() != null)   agent.setWorkingHoursEnd(request.getWorkingHoursEnd());

        return toAgentResponse(userRepository.save(agent));
    }

    // ── Private helpers ───────────────────────────────────────

    private Organisation findOrg(UUID id) {
        return organisationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Organisation", id));
    }

    private void assertSameTenant(UUID userId, UUID organisationId) {
        userRepository.findById(userId).ifPresent(user -> {
            if (!user.getOrganisationId().equals(organisationId)) {
                throw new CrossTenantAccessException();
            }
        });
    }

    private UserRole parseRole(String roleStr) {
        try {
            return UserRole.valueOf(roleStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("Invalid role: " + roleStr);
        }
    }

    private OrganisationResponse toResponse(Organisation org) {
        return OrganisationResponse.builder()
                .id(org.getId())
                .name(org.getName())
                .slug(org.getSlug())
                .industry(org.getIndustry())
                .timezone(org.getTimezone())
                .logoUrl(org.getLogoUrl())
                .subscriptionPlan(org.getSubscriptionPlan())
                .subscriptionStatus(org.getSubscriptionStatus())
                .whatsAppNumbers(org.getWhatsAppNumbers())
                .settings(org.getSettings())
                .trialEndsAt(org.getTrialEndsAt())
                .createdAt(org.getCreatedAt())
                .maxAgents(org.getMaxAgents())
                .maxWhatsAppNumbers(org.getMaxWhatsAppNumbers())
                .active(org.isActive())
                .build();
    }

    private AgentResponse toAgentResponse(User user) {
        return AgentResponse.builder()
                .id(user.getId())
                .email(user.getEmail())
                .firstName(user.getFirstName())
                .lastName(user.getLastName())
                .fullName(user.getFullName())
                .avatarUrl(user.getAvatarUrl())
                .role(user.getRole().name())
                .active(user.isActive())
                .emailVerified(user.isEmailVerified())
                .lastLoginAt(user.getLastLoginAt())
                .workingHoursStart(user.getWorkingHoursStart())
                .workingHoursEnd(user.getWorkingHoursEnd())
                .createdAt(user.getCreatedAt())
                .build();
    }
}
