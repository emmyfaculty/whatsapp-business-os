package com.whatsappbusinessos.config;

import com.whatsappbusinessos.modules.auth.security.WbosUserDetails;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;
import java.util.UUID;

/**
 * JPA Auditing — automatically populates createdBy / updatedBy on every entity.
 *
 * Reads the authenticated user's UUID from Spring's SecurityContext.
 * Returns empty Optional for system operations (startup, scheduled tasks)
 * where no user is authenticated.
 */
@Configuration
@EnableJpaAuditing(auditorAwareRef = "auditorProvider")
public class JpaAuditingConfig {

    @Bean
    public AuditorAware<UUID> auditorProvider() {
        return () -> {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || !auth.isAuthenticated()) {
                return Optional.empty();
            }
            if (auth.getPrincipal() instanceof WbosUserDetails userDetails) {
                return Optional.of(userDetails.getUserId());
            }
            return Optional.empty();
        };
    }
}
