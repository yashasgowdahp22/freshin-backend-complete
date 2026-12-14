package com.freshin.backend.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.PasswordResetToken;
import com.freshin.backend.entity.PortalType;

import jakarta.persistence.LockModeType;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {

    @Query("SELECT t FROM PasswordResetToken t JOIN FETCH t.user WHERE t.tokenHash = :tokenHash")
    Optional<PasswordResetToken> findByTokenHashWithUser(@Param("tokenHash") String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PasswordResetToken t JOIN FETCH t.user WHERE t.tokenHash = :tokenHash")
    Optional<PasswordResetToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    Optional<PasswordResetToken> findTopByUserIdAndPortalTypeOrderByCreatedAtDesc(
            Long userId,
            PortalType portalType);

    @Modifying
    @Query("UPDATE PasswordResetToken t SET t.usedAt = :usedAt "
            + "WHERE t.user.id = :userId AND t.portalType = :portalType AND t.usedAt IS NULL")
    int markUnusedTokensAsUsed(
            @Param("userId") Long userId,
            @Param("portalType") PortalType portalType,
            @Param("usedAt") LocalDateTime usedAt);

    @Modifying
    @Query("DELETE FROM PasswordResetToken t WHERE t.id = :id")
    int deleteByTokenId(@Param("id") Long id);

    @Modifying
    @Query("DELETE FROM PasswordResetToken t WHERE t.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") LocalDateTime cutoff);
}
