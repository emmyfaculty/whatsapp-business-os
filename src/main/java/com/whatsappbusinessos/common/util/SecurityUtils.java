package com.whatsappbusinessos.common.util;

import com.whatsappbusinessos.common.exception.WbosExceptions.AccessDeniedException;
import com.whatsappbusinessos.common.exception.WbosExceptions.CrossTenantAccessException;
import com.whatsappbusinessos.modules.auth.entity.UserRole;
import com.whatsappbusinessos.modules.auth.security.WbosUserDetails;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.UUID;

/**
 * Static utility for extracting the authenticated user's context
 * from Spring's SecurityContextHolder.
 *
 * Use these in controllers and services where you need to know:
 * - WHO is making the request (userId)
 * - WHICH organisation they belong to (organisationId)
 * - WHAT role they have (for fine-grained checks beyond @PreAuthorize)
 */
public final class SecurityUtils {

    private SecurityUtils() {}

    public static WbosUserDetails getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof WbosUserDetails userDetails)) {
            throw new AccessDeniedException("No authenticated user found in security context");
        }
        return userDetails;
    }

    public static UUID getCurrentUserId() {
        return getCurrentUser().getUserId();
    }

    public static UUID getCurrentOrganisationId() {
        return getCurrentUser().getOrganisationId();
    }

    public static UserRole getCurrentUserRole() {
        return getCurrentUser().getRole();
    }

    /**
     * Asserts the current user belongs to the requested organisation.
     * SYSTEM_ADMIN bypasses this check (cross-tenant access is permitted for platform admins).
     */
    public static void assertSameOrganisation(UUID targetOrganisationId) {
        WbosUserDetails user = getCurrentUser();
        if (user.getRole() == UserRole.SYSTEM_ADMIN) return; // Platform admin bypass

        if (!user.getOrganisationId().equals(targetOrganisationId)) {
            throw new CrossTenantAccessException();
        }
    }

    public static boolean isOwner() {
        return getCurrentUserRole() == UserRole.OWNER;
    }

    public static boolean isAdminOrAbove() {
        UserRole role = getCurrentUserRole();
        return role == UserRole.OWNER || role == UserRole.ADMIN || role == UserRole.SYSTEM_ADMIN;
    }

    public static boolean isSupervisorOrAbove() {
        UserRole role = getCurrentUserRole();
        return role == UserRole.OWNER || role == UserRole.ADMIN
                || role == UserRole.SUPERVISOR || role == UserRole.SYSTEM_ADMIN;
    }
}
