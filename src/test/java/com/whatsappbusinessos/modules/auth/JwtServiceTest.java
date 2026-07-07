package com.whatsappbusinessos.modules.auth;

import com.whatsappbusinessos.config.AppProperties;
import com.whatsappbusinessos.modules.auth.security.JwtService;
import com.whatsappbusinessos.modules.auth.security.WbosUserDetails;
import com.whatsappbusinessos.modules.auth.entity.User;
import com.whatsappbusinessos.modules.auth.entity.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for JwtService — no Spring context, no database.
 * Tests JWT generation, claim extraction, expiry, and validation.
 */
@DisplayName("JwtService Unit Tests")
class JwtServiceTest {

    private JwtService jwtService;
    private AppProperties appProperties;

    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID ORG_ID = UUID.randomUUID();
    private static final String EMAIL = "test@logistics.ng";
    private static final String ROLE = "OWNER";

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        appProperties.setJwt(new AppProperties.Jwt());
        appProperties.getJwt().setSecret(
                "TestSecretKeyForJwtSigningMustBeAtLeast256BitsLongForHS256AlgorithmSecurity!");
        appProperties.getJwt().setAccessTokenExpiryMs(900_000L);    // 15 min
        appProperties.getJwt().setRefreshTokenExpiryMs(604_800_000L); // 7 days

        jwtService = new JwtService(appProperties);
    }

    @Test
    @DisplayName("should generate valid access token with correct claims")
    void shouldGenerateAccessTokenWithCorrectClaims() {
        String token = jwtService.generateAccessToken(USER_ID, EMAIL, ORG_ID, ROLE);

        assertThat(token).isNotBlank();
        assertThat(jwtService.extractUsername(token)).isEqualTo(EMAIL);
        assertThat(jwtService.extractUserId(token)).isEqualTo(USER_ID);
        assertThat(jwtService.extractOrganisationId(token)).isEqualTo(ORG_ID);
        assertThat(jwtService.extractRole(token)).isEqualTo(ROLE);
    }

    @Test
    @DisplayName("should report token as valid for correct user")
    void shouldValidateTokenForCorrectUser() {
        String token = jwtService.generateAccessToken(USER_ID, EMAIL, ORG_ID, ROLE);
        WbosUserDetails userDetails = buildUserDetails(EMAIL);

        assertThat(jwtService.isTokenValid(token, userDetails)).isTrue();
    }

    @Test
    @DisplayName("should report token as invalid for different user")
    void shouldRejectTokenForDifferentUser() {
        String token = jwtService.generateAccessToken(USER_ID, EMAIL, ORG_ID, ROLE);
        WbosUserDetails otherUser = buildUserDetails("other@user.ng");

        assertThat(jwtService.isTokenValid(token, otherUser)).isFalse();
    }

    @Test
    @DisplayName("should detect expired token")
    void shouldDetectExpiredToken() {
        // Token that expired 1ms ago
        appProperties.getJwt().setAccessTokenExpiryMs(-1L);
        JwtService expiredJwtService = new JwtService(appProperties);
        String token = expiredJwtService.generateAccessToken(USER_ID, EMAIL, ORG_ID, ROLE);

        assertThat(expiredJwtService.isTokenExpired(token)).isTrue();
    }

    @Test
    @DisplayName("should generate unique refresh tokens")
    void shouldGenerateUniqueRefreshTokens() {
        String token1 = jwtService.generateRefreshToken();
        String token2 = jwtService.generateRefreshToken();

        assertThat(token1).isNotEqualTo(token2);
        assertThat(token1).isNotBlank();
    }

    @Test
    @DisplayName("should not report valid token as expired")
    void shouldNotReportValidTokenAsExpired() {
        String token = jwtService.generateAccessToken(USER_ID, EMAIL, ORG_ID, ROLE);
        assertThat(jwtService.isTokenExpired(token)).isFalse();
    }

    private WbosUserDetails buildUserDetails(String email) {
        User user = User.builder()
                .email(email)
                .passwordHash("$2a$12$hash")
                .role(UserRole.OWNER)
                .active(true)
                .emailVerified(true)
                .organisationId(ORG_ID)
                .build();
        // Set ID manually via reflection isn't needed — test only checks email matching
        return new WbosUserDetails(user);
    }
}
