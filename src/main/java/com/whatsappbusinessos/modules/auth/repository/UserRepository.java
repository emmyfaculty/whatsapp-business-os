package com.whatsappbusinessos.modules.auth.repository;

import com.whatsappbusinessos.modules.auth.entity.User;
import com.whatsappbusinessos.modules.auth.entity.UserRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    Optional<User> findByEmailVerificationToken(String token);

    Optional<User> findByPasswordResetToken(String token);

    boolean existsByEmail(String email);

    Page<User> findAllByOrganisationId(UUID organisationId, Pageable pageable);

    Page<User> findAllByOrganisationIdAndRole(UUID organisationId, UserRole role, Pageable pageable);

    long countByOrganisationIdAndActiveTrue(UUID organisationId);

    @Query("SELECT u FROM User u WHERE u.organisationId = :orgId AND u.active = true AND u.emailVerified = true")
    Page<User> findActiveVerifiedMembers(@Param("orgId") UUID organisationId, Pageable pageable);

    @Modifying
    @Query("UPDATE User u SET u.lastLoginAt = :loginTime, u.failedLoginAttempts = 0, u.lockedUntil = null WHERE u.id = :userId")
    void updateLastLogin(@Param("userId") UUID userId, @Param("loginTime") Instant loginTime);

    @Modifying
    @Query("UPDATE User u SET u.emailVerified = true, u.emailVerificationToken = null, u.emailVerificationTokenExpiry = null WHERE u.id = :userId")
    void markEmailVerified(@Param("userId") UUID userId);
}
