package com.freshin.backend.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.NotificationChannel;
import com.freshin.backend.entity.NotificationDelivery;

public interface NotificationDeliveryRepository extends JpaRepository<NotificationDelivery, Long> {

    Optional<NotificationDelivery> findByEventKeyAndChannel(String eventKey, NotificationChannel channel);

    boolean existsByEventKeyAndChannel(String eventKey, NotificationChannel channel);

    List<NotificationDelivery> findByUserIdOrderByCreatedAtDescIdDesc(Long userId);

    List<NotificationDelivery> findByOrderIdOrderByCreatedAtDescIdDesc(Long orderId);

    @Query("""
            SELECT d
            FROM NotificationDelivery d
            JOIN FETCH d.user u
            LEFT JOIN FETCH d.order o
            LEFT JOIN FETCH d.notification n
            WHERE d.id = :id
            """)
    Optional<NotificationDelivery> findByIdWithDetails(@Param("id") Long id);

    @Query("""
            SELECT d.id
            FROM NotificationDelivery d
            WHERE d.channel IN :externalChannels
              AND d.attemptCount < d.maxAttempts
              AND (
                    (d.deliveryStatus = com.freshin.backend.entity.NotificationDeliveryStatus.FAILED
                        AND (d.nextRetryAt IS NULL OR d.nextRetryAt <= :now))
                 OR (d.deliveryStatus = com.freshin.backend.entity.NotificationDeliveryStatus.QUEUED
                        AND d.createdAt <= :staleQueuedCutoff)
                 OR (d.deliveryStatus = com.freshin.backend.entity.NotificationDeliveryStatus.DISPATCHING
                        AND d.nextRetryAt IS NOT NULL
                        AND d.nextRetryAt <= :now)
              )
            ORDER BY d.nextRetryAt ASC, d.createdAt ASC, d.id ASC
            """)
    List<Long> findRetryableDeliveryIds(
            @Param("externalChannels") List<NotificationChannel> externalChannels,
            @Param("now") LocalDateTime now,
            @Param("staleQueuedCutoff") LocalDateTime staleQueuedCutoff);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE NotificationDelivery d
            SET d.deliveryStatus = com.freshin.backend.entity.NotificationDeliveryStatus.DISPATCHING,
                d.attemptCount = d.attemptCount + 1,
                d.lastAttemptAt = :now,
                d.nextRetryAt = :leaseExpiresAt,
                d.updatedAt = :now
            WHERE d.id = :id
              AND d.attemptCount < d.maxAttempts
              AND (
                    (:allowFreshQueued = true
                        AND d.deliveryStatus = com.freshin.backend.entity.NotificationDeliveryStatus.QUEUED)
                 OR (d.deliveryStatus = com.freshin.backend.entity.NotificationDeliveryStatus.QUEUED
                        AND d.createdAt <= :staleQueuedCutoff)
                 OR (d.deliveryStatus = com.freshin.backend.entity.NotificationDeliveryStatus.FAILED
                        AND (d.nextRetryAt IS NULL OR d.nextRetryAt <= :now))
                 OR (d.deliveryStatus = com.freshin.backend.entity.NotificationDeliveryStatus.DISPATCHING
                        AND d.nextRetryAt IS NOT NULL
                        AND d.nextRetryAt <= :now)
              )
            """)
    int claimForDispatch(
            @Param("id") Long id,
            @Param("allowFreshQueued") boolean allowFreshQueued,
            @Param("now") LocalDateTime now,
            @Param("staleQueuedCutoff") LocalDateTime staleQueuedCutoff,
            @Param("leaseExpiresAt") LocalDateTime leaseExpiresAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE NotificationDelivery d
            SET d.deliveryStatus = com.freshin.backend.entity.NotificationDeliveryStatus.PERMANENTLY_FAILED,
                d.failureReason = COALESCE(d.failureReason, 'Delivery worker lease expired after maximum attempts'),
                d.nextRetryAt = null,
                d.updatedAt = :now
            WHERE d.deliveryStatus = com.freshin.backend.entity.NotificationDeliveryStatus.DISPATCHING
              AND d.nextRetryAt IS NOT NULL
              AND d.nextRetryAt <= :now
              AND d.attemptCount >= d.maxAttempts
            """)
    int finalizeExpiredExhaustedClaims(@Param("now") LocalDateTime now);
}
