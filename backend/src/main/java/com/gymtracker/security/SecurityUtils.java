package com.gymtracker.security;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Shared accessors for the authenticated server-side session principal.
 */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static Long requireCurrentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof SessionUser user)
                || user.id() == null || user.id() <= 0) {
            throw new AuthenticationCredentialsNotFoundException("Authentication required");
        }
        return user.id();
    }
}
