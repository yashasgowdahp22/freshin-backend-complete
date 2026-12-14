package com.freshin.backend.security;

import java.util.Collection;
import java.util.List;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import lombok.Getter;

@Getter
public class CustomUserDetails implements UserDetails {

    private final Long id;
    private final String fullName;
    private final String email;
    private final String mobile;
    private final String password;
    private final String status;
    private final int tokenVersion;
    private final Collection<? extends GrantedAuthority> authorities;

    public CustomUserDetails(
            Long id,
            String fullName,
            String email,
            String mobile,
            String password,
            String status,
            Collection<? extends GrantedAuthority> authorities) {
        this(id, fullName, email, mobile, password, status, 0, authorities);
    }

    public CustomUserDetails(
            Long id,
            String fullName,
            String email,
            String mobile,
            String password,
            String status,
            int tokenVersion,
            Collection<? extends GrantedAuthority> authorities) {
        this.id = id;
        this.fullName = fullName;
        this.email = email;
        this.mobile = mobile;
        this.password = password;
        this.status = status;
        this.tokenVersion = tokenVersion;
        this.authorities = authorities;
    }

    public List<String> getRoleNames() {
        return authorities.stream()
                .map(GrantedAuthority::getAuthority)
                .map(auth -> auth.startsWith("ROLE_") ? auth.substring(5) : auth)
                .toList();
    }

    public boolean hasRole(String roleName) {
        String target = "ROLE_" + roleName.toUpperCase();
        return authorities.stream().anyMatch(a -> target.equalsIgnoreCase(a.getAuthority()));
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return !"BLOCKED".equalsIgnoreCase(status);
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return !"BLOCKED".equalsIgnoreCase(status) && !"INACTIVE".equalsIgnoreCase(status);
    }
}
