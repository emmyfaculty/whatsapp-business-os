package com.whatsappbusinessos.modules.auth.security;

import com.whatsappbusinessos.modules.auth.entity.User;
import com.whatsappbusinessos.modules.auth.entity.UserRole;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Custom UserDetails that carries organisation and role context.
 *
 * Stored in the Spring SecurityContext for the duration of each request.
 * Accessed via SecurityUtils throughout the application layer.
 *
 * Role is used as a GrantedAuthority so @PreAuthorize("hasAuthority('OWNER')")
 * works at the method level.
 */
@Getter
public class WbosUserDetails implements UserDetails {

    private final UUID userId;
    private final UUID organisationId;
    private final UserRole role;
    private final String email;
    private final String passwordHash;
    private final boolean active;
    private final boolean emailVerified;
    private final Collection<? extends GrantedAuthority> authorities;

    public WbosUserDetails(User user) {
        this.userId         = user.getId();
        this.organisationId = user.getOrganisationId();
        this.role           = user.getRole();
        this.email          = user.getEmail();
        this.passwordHash   = user.getPasswordHash();
        this.active         = user.isActive();
        this.emailVerified  = user.isEmailVerified();
        this.authorities    = List.of(new SimpleGrantedAuthority(user.getRole().name()));
    }

    @Override public String getUsername()              { return email; }
    @Override public String getPassword()              { return passwordHash; }
    @Override public boolean isAccountNonExpired()     { return true; }
    @Override public boolean isAccountNonLocked()      { return active; }
    @Override public boolean isCredentialsNonExpired() { return true; }
    @Override public boolean isEnabled()               { return active && emailVerified; }
}
