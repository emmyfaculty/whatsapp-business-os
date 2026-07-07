package com.whatsappbusinessos.modules.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.whatsappbusinessos.integration.BaseIntegrationTest;
import com.whatsappbusinessos.modules.auth.dto.AuthDtos.*;
import com.whatsappbusinessos.modules.auth.entity.User;
import com.whatsappbusinessos.modules.auth.entity.UserRole;
import com.whatsappbusinessos.modules.auth.repository.UserRepository;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import com.whatsappbusinessos.modules.organisation.repository.OrganisationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration tests for the Auth module.
 *
 * Tests are organized by feature using @Nested classes.
 * Each test uses a real PostgreSQL database (via Testcontainers).
 * No mocking of infrastructure — we test the full stack.
 */
@DisplayName("Auth Module Integration Tests")
class AuthIntegrationTest extends BaseIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository userRepository;
    @Autowired OrganisationRepository organisationRepository;
    @Autowired PasswordEncoder passwordEncoder;

    private static final String BASE_URL = "/api/v1/auth";
    private static final String TEST_EMAIL = "test.user@logistics.ng";
    private static final String TEST_PASSWORD = "Secure@123";
    private static final String TEST_ORG = "Test Logistics Ltd";

    @BeforeEach
    void cleanDatabase() {
        userRepository.deleteAll();
        organisationRepository.deleteAll();
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("POST /auth/register")
    class RegisterTests {

        @Test
        @DisplayName("should register new user and organisation successfully")
        void shouldRegisterSuccessfully() throws Exception {
            RegisterRequest request = buildRegisterRequest(TEST_EMAIL, TEST_PASSWORD, TEST_ORG);

            performRegister(request)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(jsonPath("$.data.email").value(TEST_EMAIL))
                    .andExpect(jsonPath("$.data.userId").isNotEmpty())
                    .andExpect(jsonPath("$.data.organisationId").isNotEmpty())
                    .andExpect(jsonPath("$.data.message").value(containsString("verify your email")));

            // Verify database state
            User savedUser = userRepository.findByEmail(TEST_EMAIL).orElseThrow();
            assertThat(savedUser.getRole()).isEqualTo(UserRole.OWNER);
            assertThat(savedUser.isEmailVerified()).isFalse();
            assertThat(savedUser.getEmailVerificationToken()).isNotNull();
            assertThat(passwordEncoder.matches(TEST_PASSWORD, savedUser.getPasswordHash())).isTrue();

            Organisation savedOrg = organisationRepository.findById(savedUser.getOrganisationId()).orElseThrow();
            assertThat(savedOrg.getName()).isEqualTo(TEST_ORG);
        }

        @Test
        @DisplayName("should reject duplicate email registration")
        void shouldRejectDuplicateEmail() throws Exception {
            // Register first
            performRegister(buildRegisterRequest(TEST_EMAIL, TEST_PASSWORD, TEST_ORG))
                    .andExpect(status().isCreated());

            // Attempt duplicate
            performRegister(buildRegisterRequest(TEST_EMAIL, TEST_PASSWORD, "Another Org"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.error.code").value("DUPLICATE_RESOURCE"));
        }

        @Test
        @DisplayName("should reject weak password")
        void shouldRejectWeakPassword() throws Exception {
            performRegister(buildRegisterRequest(TEST_EMAIL, "weakpass", TEST_ORG))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.details[*].field", hasItem("password")));
        }

        @Test
        @DisplayName("should reject missing required fields")
        void shouldRejectMissingFields() throws Exception {
            RegisterRequest incomplete = new RegisterRequest();
            // All fields empty

            performPost(BASE_URL + "/register", incomplete)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.details", hasSize(greaterThan(0))));
        }

        @Test
        @DisplayName("should store password as BCrypt hash, never plain text")
        void shouldHashPassword() throws Exception {
            performRegister(buildRegisterRequest(TEST_EMAIL, TEST_PASSWORD, TEST_ORG))
                    .andExpect(status().isCreated());

            User user = userRepository.findByEmail(TEST_EMAIL).orElseThrow();
            assertThat(user.getPasswordHash()).doesNotContain(TEST_PASSWORD);
            assertThat(user.getPasswordHash()).startsWith("$2a$");
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("POST /auth/login")
    class LoginTests {

        private User verifiedUser;

        @BeforeEach
        void setupVerifiedUser() {
            Organisation org = organisationRepository.save(Organisation.builder()
                    .name(TEST_ORG)
                    .slug("test-org-" + UUID.randomUUID().toString().substring(0, 4))
                    .build());
            org.setOrganisationId(org.getId());
            organisationRepository.save(org);

            verifiedUser = userRepository.save(User.builder()
                    .email(TEST_EMAIL)
                    .passwordHash(passwordEncoder.encode(TEST_PASSWORD))
                    .firstName("Test")
                    .lastName("User")
                    .role(UserRole.OWNER)
                    .emailVerified(true)
                    .active(true)
                    .organisationId(org.getId())
                    .build());
        }

        @Test
        @DisplayName("should login with valid credentials and return JWT tokens")
        void shouldLoginWithValidCredentials() throws Exception {
            LoginRequest request = new LoginRequest();
            request.setEmail(TEST_EMAIL);
            request.setPassword(TEST_PASSWORD);

            performPost(BASE_URL + "/login", request)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                    .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                    .andExpect(jsonPath("$.data.accessTokenExpiresAt").isNumber())
                    .andExpect(jsonPath("$.data.user.email").value(TEST_EMAIL))
                    .andExpect(jsonPath("$.data.user.role").value("OWNER"));
        }

        @Test
        @DisplayName("should reject invalid password")
        void shouldRejectInvalidPassword() throws Exception {
            LoginRequest request = new LoginRequest();
            request.setEmail(TEST_EMAIL);
            request.setPassword("WrongPassword@1");

            performPost(BASE_URL + "/login", request)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("AUTHENTICATION_FAILED"));
        }

        @Test
        @DisplayName("should lock account after 5 failed attempts")
        void shouldLockAccountAfterFailedAttempts() throws Exception {
            LoginRequest badRequest = new LoginRequest();
            badRequest.setEmail(TEST_EMAIL);
            badRequest.setPassword("Wrong@Password1");

            // 5 failed attempts
            for (int i = 0; i < 5; i++) {
                performPost(BASE_URL + "/login", badRequest)
                        .andExpect(status().isUnauthorized());
            }

            // 6th attempt — should be locked even with correct password
            LoginRequest correctRequest = new LoginRequest();
            correctRequest.setEmail(TEST_EMAIL);
            correctRequest.setPassword(TEST_PASSWORD);

            performPost(BASE_URL + "/login", correctRequest)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("ACCOUNT_LOCKED"));
        }

        @Test
        @DisplayName("should reject login for unverified email")
        void shouldRejectUnverifiedEmail() throws Exception {
            // Create unverified user
            Organisation org2 = organisationRepository.save(Organisation.builder()
                    .name("Org2")
                    .slug("org2-" + UUID.randomUUID().toString().substring(0, 4))
                    .build());
            org2.setOrganisationId(org2.getId());
            organisationRepository.save(org2);

            userRepository.save(User.builder()
                    .email("unverified@test.ng")
                    .passwordHash(passwordEncoder.encode(TEST_PASSWORD))
                    .firstName("Un")
                    .lastName("Verified")
                    .role(UserRole.OWNER)
                    .emailVerified(false)
                    .active(true)
                    .organisationId(org2.getId())
                    .build());

            LoginRequest request = new LoginRequest();
            request.setEmail("unverified@test.ng");
            request.setPassword(TEST_PASSWORD);

            performPost(BASE_URL + "/login", request)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("EMAIL_NOT_VERIFIED"));
        }
    }

    // ═══════════════════════════════════════════════════════════
    @Nested
    @DisplayName("Password Reset Flow")
    class PasswordResetTests {

        @Test
        @DisplayName("should always return 200 for password reset initiation (prevents user enumeration)")
        void shouldAlwaysReturn200ForPasswordReset() throws Exception {
            PasswordResetRequest request = new PasswordResetRequest();
            request.setEmail("nonexistent@test.ng");

            performPost(BASE_URL + "/password-reset", request)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true));
        }
    }

    // ── Test helpers ──────────────────────────────────────────

    private ResultActions performRegister(RegisterRequest request) throws Exception {
        return performPost(BASE_URL + "/register", request);
    }

    private ResultActions performPost(String url, Object body) throws Exception {
        return mockMvc.perform(post(url)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private RegisterRequest buildRegisterRequest(String email, String password, String orgName) {
        RegisterRequest req = new RegisterRequest();
        req.setFirstName("Chidi");
        req.setLastName("Okonkwo");
        req.setEmail(email);
        req.setPassword(password);
        req.setOrganisationName(orgName);
        return req;
    }
}
