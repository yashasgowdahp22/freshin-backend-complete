package com.freshin.backend.service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import com.freshin.backend.config.PasswordResetProperties;
import com.freshin.backend.dto.requestDTO.ForgotPasswordRequestDTO;
import com.freshin.backend.dto.requestDTO.ResetPasswordRequestDTO;
import com.freshin.backend.dto.requestDTO.VerifyResetTokenRequestDTO;
import com.freshin.backend.entity.PasswordResetToken;
import com.freshin.backend.entity.PortalType;
import com.freshin.backend.entity.User;
import com.freshin.backend.exception.PasswordResetException;
import com.freshin.backend.repository.PasswordResetTokenRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.UserRoleRepository;

/**
 * Portal-isolated password reset service with SHA-256 token hashing, resend cooldowns, and session revocation.
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final int TOKEN_BYTE_LENGTH = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder TOKEN_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final String UNIFORM_FORGOT_MESSAGE =
            "If an account matches that email address, password reset instructions have been sent.";

    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenRevocationService tokenRevocationService;
    private final EmailService emailService;
    private final PasswordResetProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final Map<String, Instant> cooldownTracker = new ConcurrentHashMap<>();

    public PasswordResetService(
            UserRepository userRepository,
            UserRoleRepository userRoleRepository,
            PasswordResetTokenRepository passwordResetTokenRepository,
            PasswordEncoder passwordEncoder,
            TokenRevocationService tokenRevocationService,
            EmailService emailService,
            PasswordResetProperties properties,
            TransactionTemplate transactionTemplate) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenRevocationService = tokenRevocationService;
        this.emailService = emailService;
        this.properties = properties;
        this.transactionTemplate = transactionTemplate;
    }

    public Map<String, Object> requestPasswordReset(
            PortalType portalType,
            ForgotPasswordRequestDTO request) {
        String normalizedEmail = request.getEmail().trim().toLowerCase(Locale.ROOT);
        int cooldownSeconds = Math.max(0, properties.getCooldownSeconds());
        String cooldownKey = portalType.name() + ":" + normalizedEmail;

        enforceAndAcquireInMemoryCooldown(cooldownKey, cooldownSeconds);

        IssuedResetToken issued = transactionTemplate.execute(
                status -> prepareTokenIfEligible(portalType, normalizedEmail, cooldownKey, cooldownSeconds));

        if (issued != null) {
            dispatchResetEmailAsync(portalType, issued);
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("message", UNIFORM_FORGOT_MESSAGE);
        response.put("expiresInMinutes", properties.getExpiryMinutes());
        response.put("cooldownSeconds", cooldownSeconds);
        return response;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> verifyResetToken(
            PortalType portalType,
            VerifyResetTokenRequestDTO request) {
        PasswordResetToken token = validateToken(portalType, request.getToken(), false);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("valid", true);
        response.put("expiresAt", token.getExpiresAt().toString());
        response.put("expiresInMinutes", properties.getExpiryMinutes());
        return response;
    }

    @Transactional
    public Map<String, Object> resetPassword(
            PortalType portalType,
            ResetPasswordRequestDTO request) {
        PasswordResetToken token = validateToken(portalType, request.getToken(), true);
        User user = token.getUser();

        LocalDateTime now = LocalDateTime.now();
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        int currentVersion = user.getTokenVersion() != null ? user.getTokenVersion() : 0;
        user.setTokenVersion(currentVersion + 1);
        userRepository.save(user);

        token.setUsedAt(now);
        passwordResetTokenRepository.save(token);
        passwordResetTokenRepository.markUnusedTokensAsUsed(user.getId(), portalType, now);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("message", "Password has been reset successfully. Please sign in with your new password.");
        response.put("resetAt", Instant.now().toString());
        return response;
    }

    public void clearCooldownCache() {
        cooldownTracker.clear();
    }

    private IssuedResetToken prepareTokenIfEligible(
            PortalType portalType,
            String normalizedEmail,
            String cooldownKey,
            int cooldownSeconds) {
        Optional<User> userOpt = userRepository.findByEmailIgnoreCase(normalizedEmail);
        if (userOpt.isEmpty()) {
            return null;
        }

        User user = userOpt.get();
        if (!isUserEligible(user)
                || !userRoleRepository.existsByUserIdAndRoleNameIgnoreCase(user.getId(), portalType.requiredRole())) {
            return null;
        }

        LocalDateTime now = LocalDateTime.now();
        if (cooldownSeconds > 0) {
            Optional<PasswordResetToken> latestOpt =
                    passwordResetTokenRepository.findTopByUserIdAndPortalTypeOrderByCreatedAtDesc(
                            user.getId(), portalType);
            if (latestOpt.isPresent()) {
                LocalDateTime retryAt = latestOpt.get().getCreatedAt().plusSeconds(cooldownSeconds);
                if (now.isBefore(retryAt)) {
                    long remainingSeconds = calculateRemainingSeconds(now, retryAt);
                    cooldownTracker.put(cooldownKey, Instant.now().minusSeconds(
                            Math.max(0L, cooldownSeconds - remainingSeconds)));
                    throw rateLimitedException(remainingSeconds);
                }
            }
        }

        String baseUrl = resolvePortalBaseUrl(portalType);
        if (baseUrl == null || baseUrl.isBlank()) {
            log.warn("Password reset URL is not configured for portal={}; skipping token issuance.", portalType);
            return null;
        }

        passwordResetTokenRepository.markUnusedTokensAsUsed(user.getId(), portalType, now);

        String rawToken = generateRawToken();
        String tokenHash = tokenRevocationService.hashToken(rawToken);

        PasswordResetToken resetToken = new PasswordResetToken();
        resetToken.setUser(user);
        resetToken.setPortalType(portalType);
        resetToken.setTokenHash(tokenHash);
        resetToken.setCreatedAt(now);
        resetToken.setExpiresAt(now.plusMinutes(Math.max(1, properties.getExpiryMinutes())));

        PasswordResetToken saved = passwordResetTokenRepository.saveAndFlush(resetToken);
        String resetLink = UriComponentsBuilder.fromUriString(baseUrl.trim())
                .queryParam("token", rawToken)
                .encode()
                .toUriString();

        return new IssuedResetToken(
                saved.getId(),
                user.getEmail(),
                user.getFullName(),
                resetLink);
    }

    private void dispatchResetEmailAsync(PortalType portalType, IssuedResetToken issued) {
        try {
            emailService.sendPasswordResetEmail(
                            issued.recipientEmail(),
                            issued.recipientName(),
                            portalType,
                            issued.resetLink(),
                            properties.getExpiryMinutes())
                    .whenComplete((unused, throwable) -> {
                        if (throwable != null) {
                            Throwable cause = throwable.getCause() != null ? throwable.getCause() : throwable;
                            log.warn("Failed to deliver password reset email asynchronously for portal={}: {}",
                                    portalType, cause.getMessage());
                            deleteTokenQuietly(issued.tokenId());
                        }
                    });
        } catch (RuntimeException ex) {
            log.warn("Failed to schedule password reset email delivery for portal={}: {}",
                    portalType, ex.getMessage());
            deleteTokenQuietly(issued.tokenId());
        }
    }

    private void deleteTokenQuietly(Long tokenId) {
        try {
            transactionTemplate.executeWithoutResult(
                    status -> passwordResetTokenRepository.deleteByTokenId(tokenId));
        } catch (RuntimeException ex) {
            log.warn("Failed to clean up undelivered password reset token id={}: {}", tokenId, ex.getMessage());
        }
    }

    private PasswordResetToken validateToken(
            PortalType portalType,
            String rawToken,
            boolean lockForUpdate) {
        String trimmedToken = rawToken != null ? rawToken.trim() : "";
        if (trimmedToken.isEmpty()) {
            throw new PasswordResetException(
                    HttpStatus.BAD_REQUEST,
                    "TOKEN_INVALID",
                    "Invalid or unrecognized password reset token.");
        }

        String tokenHash = tokenRevocationService.hashToken(trimmedToken);
        Optional<PasswordResetToken> tokenOpt = lockForUpdate
                ? passwordResetTokenRepository.findByTokenHashForUpdate(tokenHash)
                : passwordResetTokenRepository.findByTokenHashWithUser(tokenHash);

        PasswordResetToken token = tokenOpt.orElseThrow(() -> new PasswordResetException(
                HttpStatus.BAD_REQUEST,
                "TOKEN_INVALID",
                "Invalid or unrecognized password reset token."));

        User user = token.getUser();
        if (token.getPortalType() != portalType
                || !isUserEligible(user)
                || !userRoleRepository.existsByUserIdAndRoleNameIgnoreCase(user.getId(), portalType.requiredRole())) {
            throw new PasswordResetException(
                    HttpStatus.BAD_REQUEST,
                    "TOKEN_INVALID",
                    "Invalid or unrecognized password reset token.");
        }

        if (token.getUsedAt() != null) {
            throw new PasswordResetException(
                    HttpStatus.CONFLICT,
                    "TOKEN_USED",
                    "This password reset link has already been used or invalidated.");
        }

        if (!token.getExpiresAt().isAfter(LocalDateTime.now())) {
            throw new PasswordResetException(
                    HttpStatus.GONE,
                    "TOKEN_EXPIRED",
                    "This password reset link has expired. Please request a new one.");
        }

        return token;
    }

    private void enforceAndAcquireInMemoryCooldown(String cooldownKey, int cooldownSeconds) {
        if (cooldownSeconds <= 0) {
            return;
        }
        Instant now = Instant.now();
        final long[] remainingHolder = new long[] { 0L };

        cooldownTracker.compute(cooldownKey, (key, lastAttempt) -> {
            if (lastAttempt != null) {
                Instant retryAt = lastAttempt.plusSeconds(cooldownSeconds);
                if (now.isBefore(retryAt)) {
                    remainingHolder[0] = calculateRemainingSeconds(now, retryAt);
                    return lastAttempt;
                }
            }
            return now;
        });

        if (remainingHolder[0] > 0L) {
            throw rateLimitedException(remainingHolder[0]);
        }

        if (cooldownTracker.size() > 1000) {
            Instant cutoff = now.minusSeconds(Math.max(60, cooldownSeconds));
            cooldownTracker.entrySet().removeIf(entry -> entry.getValue().isBefore(cutoff));
        }
    }

    private long calculateRemainingSeconds(Instant now, Instant retryAt) {
        Duration remaining = Duration.between(now, retryAt);
        long seconds = remaining.getSeconds() + (remaining.toMillisPart() > 0 ? 1L : 0L);
        return Math.max(1L, seconds);
    }

    private long calculateRemainingSeconds(LocalDateTime now, LocalDateTime retryAt) {
        Duration remaining = Duration.between(now, retryAt);
        long seconds = remaining.getSeconds() + (remaining.toNanosPart() > 0 ? 1L : 0L);
        return Math.max(1L, seconds);
    }

    private PasswordResetException rateLimitedException(long remainingSeconds) {
        return new PasswordResetException(
                HttpStatus.TOO_MANY_REQUESTS,
                "RATE_LIMITED",
                "Please wait " + remainingSeconds + " seconds before requesting another password reset.",
                remainingSeconds);
    }

    private String resolvePortalBaseUrl(PortalType portalType) {
        return portalType == PortalType.ADMIN ? properties.getAdminUrl() : properties.getCustomerUrl();
    }

    private boolean isUserEligible(User user) {
        return user != null
                && !"BLOCKED".equalsIgnoreCase(user.getStatus())
                && !"INACTIVE".equalsIgnoreCase(user.getStatus());
    }

    private String generateRawToken() {
        byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
        SECURE_RANDOM.nextBytes(bytes);
        return TOKEN_ENCODER.encodeToString(bytes);
    }

    private record IssuedResetToken(
            Long tokenId,
            String recipientEmail,
            String recipientName,
            String resetLink) {
    }
}
