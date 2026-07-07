package com.whatsappbusinessos.modules.auth.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.whatsappbusinessos.modules.auth.entity.UserRole;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * Auth module DTOs — grouped by operation.
 *
 * All request DTOs use Bean Validation annotations.
 * All response DTOs use @Schema for Swagger documentation.
 */
public final class AuthDtos {

    private AuthDtos() {}

    // ── REGISTER ──────────────────────────────────────────────

    @Getter
    @Setter
    @Schema(description = "New user registration request")
    public static class RegisterRequest {

        @NotBlank(message = "First name is required")
        @Size(min = 2, max = 100, message = "First name must be between 2 and 100 characters")
        @Schema(description = "User's first name", example = "Chidi")
        private String firstName;

        @NotBlank(message = "Last name is required")
        @Size(min = 2, max = 100, message = "Last name must be between 2 and 100 characters")
        @Schema(description = "User's last name", example = "Okonkwo")
        private String lastName;

        @NotBlank(message = "Email is required")
        @Email(message = "Must be a valid email address")
        @Schema(description = "Business email address", example = "chidi@logistics.ng")
        private String email;

        @NotBlank(message = "Password is required")
        @Size(min = 8, max = 128, message = "Password must be between 8 and 128 characters")
        @Pattern(
                regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[@$!%*?&])[A-Za-z\\d@$!%*?&]{8,}$",
                message = "Password must contain at least one uppercase letter, one lowercase letter, one digit, and one special character"
        )
        @Schema(description = "Password (min 8 chars, mixed case, number, special char)", example = "Secure@123")
        private String password;

        @NotBlank(message = "Organisation name is required")
        @Size(min = 2, max = 200, message = "Organisation name must be between 2 and 200 characters")
        @Schema(description = "Business/organisation name", example = "SwiftExpress Logistics Ltd")
        private String organisationName;
    }

    // ── LOGIN ─────────────────────────────────────────────────

    @Getter
    @Setter
    @Schema(description = "Login credentials")
    public static class LoginRequest {

        @NotBlank(message = "Email is required")
        @Email(message = "Must be a valid email address")
        @Schema(description = "Registered email address", example = "chidi@logistics.ng")
        private String email;

        @NotBlank(message = "Password is required")
        @Schema(description = "Account password", example = "Secure@123")
        private String password;

        @Schema(description = "Device/browser information for session tracking", example = "Chrome 120 / macOS")
        private String deviceInfo;
    }

    // ── TOKEN REFRESH ─────────────────────────────────────────

    @Getter
    @Setter
    @Schema(description = "Refresh token request")
    public static class RefreshTokenRequest {

        @NotBlank(message = "Refresh token is required")
        @Schema(description = "The refresh token received at login")
        private String refreshToken;
    }

    // ── PASSWORD RESET ────────────────────────────────────────

    @Getter
    @Setter
    @Schema(description = "Password reset initiation")
    public static class PasswordResetRequest {

        @NotBlank(message = "Email is required")
        @Email(message = "Must be a valid email address")
        @Schema(description = "Email address to send reset link to", example = "chidi@logistics.ng")
        private String email;
    }

    @Getter
    @Setter
    @Schema(description = "Password reset confirmation with token")
    public static class PasswordResetConfirmRequest {

        @NotBlank(message = "Reset token is required")
        @Schema(description = "Token from the reset email link")
        private String token;

        @NotBlank(message = "New password is required")
        @Size(min = 8, max = 128)
        @Pattern(
                regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[@$!%*?&])[A-Za-z\\d@$!%*?&]{8,}$",
                message = "Password must contain at least one uppercase letter, one lowercase letter, one digit, and one special character"
        )
        @Schema(description = "New password")
        private String newPassword;
    }

    // ── RESPONSES ─────────────────────────────────────────────

    @Getter
    @Builder
    @Schema(description = "Authentication response with JWT tokens")
    public static class AuthResponse {

        @Schema(description = "Short-lived access token (15 min)", example = "eyJhbGciOiJSUzI1NiJ9...")
        private final String accessToken;

        @Schema(description = "Long-lived refresh token (7 days)")
        private final String refreshToken;

        @Schema(description = "Access token expiry in epoch milliseconds")
        private final long accessTokenExpiresAt;

        @Schema(description = "Authenticated user details")
        private final UserSummary user;
    }

    @Getter
    @Builder
    @Schema(description = "Authenticated user summary")
    public static class UserSummary {

        @Schema(description = "User UUID", example = "550e8400-e29b-41d4-a716-446655440000")
        private final UUID id;

        @Schema(description = "User's email", example = "chidi@logistics.ng")
        private final String email;

        @Schema(description = "Full name", example = "Chidi Okonkwo")
        private final String fullName;

        @Schema(description = "Avatar URL")
        private final String avatarUrl;

        @Schema(description = "Platform role", example = "OWNER")
        private final UserRole role;

        @Schema(description = "Organisation UUID")
        private final UUID organisationId;

        @Schema(description = "Organisation name", example = "SwiftExpress Logistics Ltd")
        private final String organisationName;

        @Schema(description = "Whether email is verified")
        private final boolean emailVerified;
    }

    @Getter
    @Builder
    @Schema(description = "Registration response")
    public static class RegisterResponse {

        @Schema(description = "Created user UUID")
        private final UUID userId;

        @Schema(description = "Created organisation UUID")
        private final UUID organisationId;

        @Schema(description = "User's email (verification email sent to this address)")
        private final String email;

        @Schema(description = "Confirmation message")
        private final String message;
    }
}
