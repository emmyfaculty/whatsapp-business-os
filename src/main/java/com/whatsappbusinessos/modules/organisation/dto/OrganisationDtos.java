package com.whatsappbusinessos.modules.organisation.dto;

import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class OrganisationDtos {

    private OrganisationDtos() {}

    @Getter
    @Setter
    @Schema(description = "Update organisation profile")
    public static class UpdateOrganisationRequest {

        @Size(min = 2, max = 200)
        @Schema(description = "Organisation display name", example = "SwiftExpress Logistics Ltd")
        private String name;

        @Size(max = 100)
        @Schema(description = "Industry vertical", example = "Logistics & Courier")
        private String industry;

        @Schema(description = "IANA timezone", example = "Africa/Lagos")
        private String timezone;

        @Schema(description = "Logo URL (upload via /api/v1/media first)")
        private String logoUrl;

        @Schema(description = "Organisation-level settings map")
        private Map<String, Object> settings;
    }

    @Getter
    @Setter
    @Schema(description = "Invite a new agent to the organisation")
    public static class InviteAgentRequest {

        @NotBlank @Email
        @Schema(description = "Email address of the person to invite", example = "agent@logistics.ng")
        private String email;

        @NotBlank
        @Schema(description = "First name", example = "Amaka")
        private String firstName;

        @NotBlank
        @Schema(description = "Last name", example = "Eze")
        private String lastName;

        @NotNull
        @Schema(description = "Role to assign", example = "AGENT",
                allowableValues = {"ADMIN", "SUPERVISOR", "AGENT"})
        private String role;
    }

    @Getter
    @Builder
    @Schema(description = "Organisation details response")
    public static class OrganisationResponse {

        private final UUID id;
        private final String name;
        private final String slug;
        private final String industry;
        private final String timezone;
        private final String logoUrl;
        private final Organisation.SubscriptionPlan subscriptionPlan;
        private final Organisation.SubscriptionStatus subscriptionStatus;
        private final List<String> whatsAppNumbers;
        private final Map<String, Object> settings;
        private final Instant trialEndsAt;
        private final Instant createdAt;

        // Plan limit info
        private final int maxAgents;
        private final int maxWhatsAppNumbers;
        private final boolean active;
    }

    @Getter
    @Builder
    @Schema(description = "Agent/member of an organisation")
    public static class AgentResponse {
        private final UUID id;
        private final String email;
        private final String firstName;
        private final String lastName;
        private final String fullName;
        private final String avatarUrl;
        private final String role;
        private final boolean active;
        private final boolean emailVerified;
        private final Instant lastLoginAt;
        private final String workingHoursStart;
        private final String workingHoursEnd;
        private final Instant createdAt;
    }

    @Getter
    @Setter
    @Schema(description = "Update an agent's role or status")
    public static class UpdateAgentRequest {

        @Schema(description = "New role", allowableValues = {"ADMIN", "SUPERVISOR", "AGENT"})
        private String role;

        @Schema(description = "Activate or deactivate the agent")
        private Boolean active;

        @Pattern(regexp = "^([01]\\d|2[0-3]):([0-5]\\d)$",
                message = "Working hours must be in HH:mm format")
        private String workingHoursStart;

        @Pattern(regexp = "^([01]\\d|2[0-3]):([0-5]\\d)$",
                message = "Working hours must be in HH:mm format")
        private String workingHoursEnd;
    }
}
