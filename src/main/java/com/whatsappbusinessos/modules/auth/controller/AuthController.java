package com.whatsappbusinessos.modules.auth.controller;

import com.whatsappbusinessos.common.response.ApiResponse;
import com.whatsappbusinessos.modules.auth.dto.AuthDtos.*;
import com.whatsappbusinessos.modules.auth.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Auth controller — registration, login, token refresh, password reset.
 *
 * All endpoints in this controller are PUBLIC (no JWT required).
 * Security is enforced in SecurityConfig via permitAll() on auth routes.
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "User registration, login, token management, and password reset")
@SecurityRequirements   // No security required on any auth endpoint
public class AuthController {

    private final AuthService authService;

    // ── POST /api/v1/auth/register ────────────────────────────

    @PostMapping("/register")
    @Operation(
            summary = "Register new user and organisation",
            description = """
                    Creates a new user account and organisation in a single operation.
                    The registering user becomes the OWNER of the new organisation.
                    A verification email is sent to the provided address.
                    The account cannot be used until the email is verified.
                    """
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201",
                    description = "Registration successful — verification email sent"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400",
                    description = "Validation failed — check 'details' for field errors"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409",
                    description = "Email address already registered"),
    })
    public ResponseEntity<ApiResponse<RegisterResponse>> register(
            @Valid @RequestBody RegisterRequest request) {

        RegisterResponse response = authService.register(request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success(response, "Registration successful. Please verify your email."));
    }

    // ── POST /api/v1/auth/login ───────────────────────────────

    @PostMapping("/login")
    @Operation(
            summary = "Login and receive JWT tokens",
            description = """
                    Authenticates user credentials and returns:
                    - `accessToken`: Use in `Authorization: Bearer <token>` header (expires in 15 min)
                    - `refreshToken`: Use to silently renew access tokens (expires in 7 days)
                    
                    After 5 failed attempts, the account is locked for 15 minutes.
                    """
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
                    description = "Login successful"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401",
                    description = "Invalid credentials"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409",
                    description = "Email not verified"),
    })
    public ResponseEntity<ApiResponse<AuthResponse>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest) {

        AuthResponse response = authService.login(request, httpRequest);
        return ResponseEntity.ok(ApiResponse.success(response, "Login successful"));
    }

    // ── POST /api/v1/auth/refresh ─────────────────────────────

    @PostMapping("/refresh")
    @Operation(
            summary = "Refresh access token",
            description = """
                    Issues a new access + refresh token pair using a valid refresh token.
                    The old refresh token is immediately invalidated (rotation pattern).
                    
                    Call this silently when `accessToken` is close to expiry.
                    If the refresh token is invalid or revoked, all sessions are terminated
                    as a security precaution.
                    """
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
                    description = "New token pair issued"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401",
                    description = "Refresh token invalid, expired, or revoked"),
    })
    public ResponseEntity<ApiResponse<AuthResponse>> refresh(
            @Valid @RequestBody RefreshTokenRequest request,
            HttpServletRequest httpRequest) {

        AuthResponse response = authService.refresh(request, httpRequest);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    // ── POST /api/v1/auth/logout ──────────────────────────────

    @PostMapping("/logout")
    @Operation(
            summary = "Logout and revoke refresh token",
            description = "Revokes the provided refresh token. The access token expires naturally (15 min)."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
                    description = "Logout successful"),
    })
    public ResponseEntity<ApiResponse<Void>> logout(
            @Valid @RequestBody RefreshTokenRequest request) {

        authService.logout(request.getRefreshToken());
        return ResponseEntity.ok(ApiResponse.successMessage("Logged out successfully"));
    }

    // ── GET /api/v1/auth/verify-email ─────────────────────────

    @GetMapping("/verify-email")
    @Operation(
            summary = "Verify email address",
            description = "Validates the email verification token sent to the user's email after registration."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
                    description = "Email verified successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401",
                    description = "Token invalid or expired"),
    })
    public ResponseEntity<ApiResponse<Void>> verifyEmail(
            @RequestParam("token") String token) {

        authService.verifyEmail(token);
        return ResponseEntity.ok(ApiResponse.successMessage("Email verified successfully. You can now log in."));
    }

    // ── POST /api/v1/auth/password-reset ─────────────────────

    @PostMapping("/password-reset")
    @Operation(
            summary = "Initiate password reset",
            description = """
                    Sends a password reset link to the provided email address.
                    Always returns 200 regardless of whether the email is registered
                    (prevents user enumeration attacks).
                    """
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
                    description = "Reset email sent (if email exists in system)"),
    })
    public ResponseEntity<ApiResponse<Void>> initiatePasswordReset(
            @Valid @RequestBody PasswordResetRequest request) {

        authService.initiatePasswordReset(request);
        return ResponseEntity.ok(ApiResponse.successMessage(
                "If your email is registered, you will receive a password reset link shortly."));
    }

    // ── POST /api/v1/auth/password-reset/confirm ──────────────

    @PostMapping("/password-reset/confirm")
    @Operation(
            summary = "Confirm password reset with token",
            description = "Sets a new password using the token from the reset email. All active sessions are terminated."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
                    description = "Password reset successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401",
                    description = "Token invalid or expired"),
    })
    public ResponseEntity<ApiResponse<Void>> confirmPasswordReset(
            @Valid @RequestBody PasswordResetConfirmRequest request) {

        authService.confirmPasswordReset(request);
        return ResponseEntity.ok(ApiResponse.successMessage("Password reset successfully. Please log in with your new password."));
    }
}
