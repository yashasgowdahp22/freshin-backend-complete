package com.freshin.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;

class JwtServiceTest {

    private static final String VALID_SECRET = "fresh-in-unit-test-secret-key-at-least-32-bytes";

    private JwtService createJwtService(String secret, long expirationMs) {
        JwtProperties props = new JwtProperties();
        props.setSecret(secret);
        props.setExpirationMs(expirationMs);
        JwtService service = new JwtService(props);
        service.init();
        return service;
    }

    private CustomUserDetails sampleUser() {
        return sampleUser(0);
    }

    private CustomUserDetails sampleUser(int tokenVersion) {
        return new CustomUserDetails(
                42L,
                "Ananya Rao",
                "ananya@fresh.in",
                "9876543210",
                "encoded-hash",
                "ACTIVE",
                tokenVersion,
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
    }

    @Test
    void rejectsMissingOrShortJwtSecret() {
        assertThatThrownBy(() -> createJwtService("", 60_000L))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> createJwtService("too-short-secret", 60_000L))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void generatesAndValidatesTokenWithClaims() {
        JwtService jwtService = createJwtService(VALID_SECRET, 60_000L);
        CustomUserDetails user = sampleUser();

        String token = jwtService.generateToken(user);

        assertThat(jwtService.extractUsername(token)).isEqualTo("ananya@fresh.in");
        assertThat(jwtService.extractUserId(token)).isEqualTo(42L);
        assertThat(jwtService.extractRoles(token)).containsExactly("CUSTOMER");
        assertThat(jwtService.isTokenValid(token, user)).isTrue();
    }

    @Test
    void rejectsTamperedToken() {
        JwtService jwtService = createJwtService(VALID_SECRET, 60_000L);
        String token = jwtService.generateToken(sampleUser());
        String tampered = token.substring(0, token.length() - 4) + "abcd";

        assertThatThrownBy(() -> jwtService.extractUsername(tampered))
                .isInstanceOf(SignatureException.class);
    }

    @Test
    void rejectsExpiredToken() throws InterruptedException {
        JwtService jwtService = createJwtService(VALID_SECRET, 1L);
        CustomUserDetails user = sampleUser();
        String token = jwtService.generateToken(user);

        Thread.sleep(25L);

        assertThatThrownBy(() -> jwtService.isTokenValid(token, user))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void generatesDistinctTokensWithinSameSecondAndExtractsExpiration() {
        JwtService jwtService = createJwtService(VALID_SECRET, 60_000L);
        CustomUserDetails user = sampleUser();

        String first = jwtService.generateToken(user);
        String second = jwtService.generateToken(user);

        assertThat(first).isNotEqualTo(second);
        LocalDateTime expiresAt = jwtService.extractExpirationDateTime(first);
        assertThat(expiresAt).isAfter(LocalDateTime.now().minusSeconds(1));
    }

    @Test
    void embedsAndEnforcesTokenVersionClaimAndSupportsLegacyTokensAtVersionZero() {
        JwtService jwtService = createJwtService(VALID_SECRET, 60_000L);
        CustomUserDetails versionZeroUser = sampleUser(0);
        CustomUserDetails versionOneUser = sampleUser(1);

        String v0Token = jwtService.generateToken(versionZeroUser);
        String v1Token = jwtService.generateToken(versionOneUser);

        assertThat(jwtService.extractTokenVersion(v0Token)).isZero();
        assertThat(jwtService.extractTokenVersion(v1Token)).isEqualTo(1);
        assertThat(jwtService.isTokenValid(v0Token, versionZeroUser)).isTrue();
        assertThat(jwtService.isTokenValid(v0Token, versionOneUser)).isFalse();
        assertThat(jwtService.isTokenValid(v1Token, versionOneUser)).isTrue();
        assertThat(jwtService.isTokenValid(v1Token, versionZeroUser)).isFalse();

        // Legacy JWT without a tokenVersion claim defaults to version 0
        Instant now = Instant.now();
        String legacyTokenWithoutVersionClaim = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject("ananya@fresh.in")
                .claim("userId", 42L)
                .claim("roles", List.of("CUSTOMER"))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(VALID_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();

        assertThat(jwtService.extractTokenVersion(legacyTokenWithoutVersionClaim)).isZero();
        assertThat(jwtService.isTokenValid(legacyTokenWithoutVersionClaim, versionZeroUser)).isTrue();
        assertThat(jwtService.isTokenValid(legacyTokenWithoutVersionClaim, versionOneUser)).isFalse();
    }
}
