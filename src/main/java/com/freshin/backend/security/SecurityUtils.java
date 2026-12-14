package com.freshin.backend.security;

import java.util.Objects;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class SecurityUtils {

    public CustomUserDetails getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof CustomUserDetails userDetails)) {
            throw new InsufficientAuthenticationException("Authentication is required.");
        }
        return userDetails;
    }

    public Long getCurrentUserId() {
        return getCurrentUser().getId();
    }

    public boolean isCurrentUserAdmin() {
        return getCurrentUser().hasRole("ADMIN");
    }

    public void requireCustomerOwnership(Long resourceOwnerId) {
        Long currentUserId = getCurrentUserId();
        if (!Objects.equals(currentUserId, resourceOwnerId)) {
            throw new AccessDeniedException("You do not have permission to access this customer resource.");
        }
    }

    public void requireOwnerOrAdmin(Long resourceOwnerId) {
        CustomUserDetails current = getCurrentUser();
        if (!current.hasRole("ADMIN") && !Objects.equals(current.getId(), resourceOwnerId)) {
            throw new AccessDeniedException("You do not have permission to access this resource.");
        }
    }
}
