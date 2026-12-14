package com.freshin.backend.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.freshin.backend.entity.RevokedToken;
import com.freshin.backend.repository.RevokedTokenRepository;
import com.freshin.backend.repository.UserRepository;

@Service
public class TokenRevocationService {

    private static final Logger log = LoggerFactory.getLogger(TokenRevocationService.class);

    private final RevokedTokenRepository revokedTokenRepository;
    private final UserRepository userRepository;
    private final TransactionTemplate transactionTemplate;

    public TokenRevocationService(
            RevokedTokenRepository revokedTokenRepository,
            UserRepository userRepository,
            PlatformTransactionManager transactionManager) {
        this.revokedTokenRepository = revokedTokenRepository;
        this.userRepository = userRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Transactional(readOnly = true)
    public boolean isTokenRevoked(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        return revokedTokenRepository.existsByTokenHash(hashToken(token.trim()));
    }

    public void revokeToken(String token, Long userId, LocalDateTime expiresAt) {
        if (token == null || token.isBlank() || userId == null || expiresAt == null) {
            throw new IllegalArgumentException("Token, userId, and expiresAt are required for revocation.");
        }
        String tokenHash = hashToken(token.trim());
        if (revokedTokenRepository.existsByTokenHash(tokenHash)) {
            return;
        }

        try {
            transactionTemplate.executeWithoutResult(status -> {
                if (revokedTokenRepository.existsByTokenHash(tokenHash)) {
                    return;
                }
                RevokedToken revokedToken = new RevokedToken();
                revokedToken.setTokenHash(tokenHash);
                revokedToken.setUser(userRepository.getReferenceById(userId));
                revokedToken.setExpiresAt(expiresAt);
                revokedToken.setRevokedAt(LocalDateTime.now());
                revokedTokenRepository.saveAndFlush(revokedToken);
            });
        } catch (DataIntegrityViolationException ex) {
            if (revokedTokenRepository.existsByTokenHash(tokenHash)) {
                return;
            }
            throw ex;
        }
    }

    public void purgeExpiredTokensQuietly() {
        try {
            transactionTemplate.executeWithoutResult(status ->
                    revokedTokenRepository.deleteExpiredBefore(LocalDateTime.now()));
        } catch (RuntimeException ex) {
            log.warn("Failed to purge expired revoked tokens: {}", ex.getMessage());
        }
    }

    public String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashBytes);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable", ex);
        }
    }
}
