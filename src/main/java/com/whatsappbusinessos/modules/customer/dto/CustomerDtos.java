package com.whatsappbusinessos.modules.customer.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CustomerDtos {

    private CustomerDtos() {}

    @Getter
    @Setter
    @Schema(description = "Update customer profile fields")
    public static class UpdateCustomerRequest {
        @Schema(description = "Customer's display name", example = "Bello Musa")
        private String fullName;

        @Schema(description = "Customer email address", example = "bello@example.com")
        private String email;

        @Schema(description = "Customer location", example = "Lagos Island")
        private String location;

        @Schema(description = "Labels to assign (replaces existing)", example = "[\"vip\", \"repeat-buyer\"]")
        private List<String> labels;

        @Schema(description = "Custom fields (merged with existing)", example = "{\"order_id\": \"ORD-001\"}")
        private Map<String, Object> customFields;
    }

    @Getter
    @Builder
    @Schema(description = "Customer profile response")
    public static class CustomerResponse {
        private final UUID id;
        private final String phoneNumber;
        private final String fullName;
        private final String displayName;
        private final String email;
        private final String location;
        private final String waProfileName;
        private final List<String> labels;
        private final Map<String, Object> customFields;
        private final boolean optOut;
        private final int engagementScore;
        private final Instant lastInteractionAt;
        private final Instant createdAt;
    }
}
