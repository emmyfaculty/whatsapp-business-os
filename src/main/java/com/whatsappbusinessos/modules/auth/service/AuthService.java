package com.whatsappbusinessos.modules.auth.service;

import com.whatsappbusinessos.common.exception.WbosExceptions.*;
import com.whatsappbusinessos.modules.auth.dto.AuthDtos.*;
import com.whatsappbusinessos.modules.auth.entity.RefreshToken;
import com.whatsappbusinessos.modules.auth.entity.User;
import com.whatsappbusinessos.modules.auth.entity.UserRole;
import com.whatsappbusinessos.modules.auth.repository.RefreshTokenRepository;
import com.whatsappbusinessos.modules.auth.repository.UserRepository;
import com.whatsappbusinessos.modules.auth.security.JwtService;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import com.whatsappbusinessos.modules.organisation.repository.OrganisationRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.RandomStringUtils;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Auth service — owns all authentication business logic.
 *
 * Design decisions:
 * - Registration creates both User and Organisation atomically (same transaction)
 * - Refresh tokens use opaque UUIDs stored in DB (not JWT) for revocation support
 * - Brute-force protection is tracked on the User entity itself
 * - Email verification is required before login (configurable)
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final OrganisationRepository organisationRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final ApplicationEventPublisher eventPublisher;

    // ── Registration ──────────────────────────────────────────

    /**
     * Registers a new user and creates their organisation in a single transaction.
     * Sends a verification email after commit.
     */
    @Transactional
    public RegisterResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail().toLowerCase())) {
            throw new DuplicateResourceException("User", "email", request.getEmail());
        }

        // Create organisation first
        Organisation organisation = Organisation.builder()
                .name(request.getOrganisationName())
                .slug(generateSlug(request.getOrganisationName()))
                .build();
        organisation = organisationRepository.save(organisation);

        // Create owner user
        String verificationToken = generateSecureToken();
        User user = User.builder()
                .email(request.getEmail().toLowerCase())
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .firstName(request.getFirstName())
                .lastName(request.getLastName())
                .role(UserRole.OWNER)
                .emailVerificationToken(verificationToken)
                .emailVerificationTokenExpiry(Instant.now().plusSeconds(24 * 3600))
                .emailVerified(false)
                .organisationId(organisation.getId())
                .build();

        user = userRepository.save(user);

        // Set createdBy on org to the owner
        organisation.setCreatedBy(user.getId());
        organisation.setOrganisationId(organisation.getId()); // org is its own tenant root

        log.info("New registration: user={}, org={}", user.getId(), organisation.getId());

        // TODO: publish UserRegisteredEvent → EmailService sends verification email
        // eventPublisher.publishEvent(new UserRegisteredEvent(user, verificationToken));

        return RegisterResponse.builder()
                .userId(user.getId())
                .organisationId(organisation.getId())
                .email(user.getEmail())
                .message("Registration successful. Please check your email to verify your account.")
                .build();
    }

    // ── Login ─────────────────────────────────────────────────

    @Transactional
    public AuthResponse login(LoginRequest request, HttpServletRequest httpRequest) {
        User user = userRepository.findByEmail(request.getEmail().toLowerCase())
                .orElseThrow(() -> new AuthenticationException("Invalid email or password"));

        if (user.isAccountLocked()) {
            throw new AccountLockedException();
        }

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            user.incrementFailedAttempts();
            userRepository.save(user);
            log.warn("Failed login attempt for user={} (attempts={})",
                    user.getId(), user.getFailedLoginAttempts());
            throw new AuthenticationException("Invalid email or password");
        }

        if (!user.isEmailVerified()) {
            throw new EmailNotVerifiedException();
        }

        if (!user.isActive()) {
            throw new AuthenticationException("Your account has been deactivated. Please contact your administrator.");
        }

        // Successful login — reset lockout and record login time
        user.resetFailedAttempts();
        userRepository.updateLastLogin(user.getId(), Instant.now());

        Organisation organisation = organisationRepository.findById(user.getOrganisationId())
                .orElseThrow(() -> new ResourceNotFoundException("Organisation", user.getOrganisationId()));

        return buildAuthResponse(user, organisation, request.getDeviceInfo(),
                getClientIp(httpRequest));
    }

    // ── Token Refresh ─────────────────────────────────────────

    @Transactional
    public AuthResponse refresh(RefreshTokenRequest request, HttpServletRequest httpRequest) {
        RefreshToken refreshToken = refreshTokenRepository.findByToken(request.getRefreshToken())
                .orElseThrow(() -> new InvalidTokenException("Refresh token not found"));

        if (!refreshToken.isValid()) {
            // Token expired or revoked — revoke all user tokens (possible theft)
            refreshTokenRepository.revokeAllByUserId(refreshToken.getUser().getId());
            throw new InvalidTokenException("Refresh token is expired or has been revoked");
        }

        User user = refreshToken.getUser();
        Organisation organisation = organisationRepository.findById(user.getOrganisationId())
                .orElseThrow(() -> new ResourceNotFoundException("Organisation", user.getOrganisationId()));

        // Rotate: revoke old, issue new
        refreshToken.setRevoked(true);
        refreshTokenRepository.save(refreshToken);

        return buildAuthResponse(user, organisation, refreshToken.getDeviceInfo(),
                getClientIp(httpRequest));
    }

    // ── Logout ────────────────────────────────────────────────

    @Transactional
    public void logout(String refreshToken) {
        refreshTokenRepository.findByToken(refreshToken)
                .ifPresent(token -> {
                    token.setRevoked(true);
                    refreshTokenRepository.save(token);
                    log.info("Refresh token revoked for user={}", token.getUser().getId());
                });
    }

    // ── Email Verification ────────────────────────────────────

    @Transactional
    public void verifyEmail(String token) {
        User user = userRepository.findByEmailVerificationToken(token)
                .orElseThrow(() -> new InvalidTokenException("Email verification token is invalid or has already been used"));

        if (Instant.now().isAfter(user.getEmailVerificationTokenExpiry())) {
            throw new InvalidTokenException("Email verification token has expired. Please request a new one.");
        }

        userRepository.markEmailVerified(user.getId());
        log.info("Email verified for user={}", user.getId());
    }

    // ── Password Reset ────────────────────────────────────────

    @Transactional
    public void initiatePasswordReset(PasswordResetRequest request) {
        // Always return success even if email not found — prevents user enumeration
        userRepository.findByEmail(request.getEmail().toLowerCase()).ifPresent(user -> {
            String resetToken = generateSecureToken();
            user.setPasswordResetToken(passwordEncoder.encode(resetToken));
            user.setPasswordResetTokenExpiry(Instant.now().plusSeconds(3600)); // 1 hour
            userRepository.save(user);

            log.info("Password reset initiated for user={}", user.getId());
            // TODO: publish PasswordResetRequestedEvent → EmailService
        });
    }

    @Transactional
    public void confirmPasswordReset(PasswordResetConfirmRequest request) {
        User user = userRepository.findByPasswordResetToken(request.getToken())
                .orElseThrow(() -> new InvalidTokenException("Password reset token is invalid"));

        if (Instant.now().isAfter(user.getPasswordResetTokenExpiry())) {
            throw new InvalidTokenException("Password reset token has expired");
        }

        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        user.setPasswordResetToken(null);
        user.setPasswordResetTokenExpiry(null);
        user.resetFailedAttempts();
        userRepository.save(user);

        // Revoke all refresh tokens for security
        refreshTokenRepository.revokeAllByUserId(user.getId());
        log.info("Password reset completed for user={}", user.getId());
    }

    // ── Private Helpers ───────────────────────────────────────

    private AuthResponse buildAuthResponse(User user, Organisation organisation,
                                           String deviceInfo, String ipAddress) {
        String accessToken = jwtService.generateAccessToken(
                user.getId(), user.getEmail(),
                organisation.getId(), user.getRole().name());

        String rawRefreshToken = jwtService.generateRefreshToken();
        RefreshToken refreshToken = RefreshToken.builder()
                .token(rawRefreshToken)
                .user(user)
                .expiresAt(Instant.now().plusSeconds(7 * 24 * 3600))
                .deviceInfo(deviceInfo)
                .ipAddress(ipAddress)
                .build();
        refreshTokenRepository.save(refreshToken);

        return AuthResponse.builder()
                .accessToken(accessToken)
                .refreshToken(rawRefreshToken)
                .accessTokenExpiresAt(Instant.now().plusMillis(900_000L).toEpochMilli())
                .user(UserSummary.builder()
                        .id(user.getId())
                        .email(user.getEmail())
                        .fullName(user.getFullName())
                        .avatarUrl(user.getAvatarUrl())
                        .role(user.getRole())
                        .organisationId(organisation.getId())
                        .organisationName(organisation.getName())
                        .emailVerified(user.isEmailVerified())
                        .build())
                .build();
    }

    private String generateSecureToken() {
        return RandomStringUtils.randomAlphanumeric(64);
    }

    private String generateSlug(String name) {
        return name.toLowerCase()
                .replaceAll("[^a-z0-9\\s-]", "")
                .replaceAll("\\s+", "-")
                .replaceAll("-+", "-")
                + "-" + RandomStringUtils.randomNumeric(4);
    }

    private String getClientIp(HttpServletRequest request) {
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isEmpty()) {
            return xForwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
