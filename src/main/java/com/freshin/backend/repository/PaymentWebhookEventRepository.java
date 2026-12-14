package com.freshin.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.PaymentWebhookEvent;

import jakarta.persistence.LockModeType;

public interface PaymentWebhookEventRepository extends JpaRepository<PaymentWebhookEvent, Long> {

    Optional<PaymentWebhookEvent> findByEventId(String eventId);

    @Query("SELECT e.id FROM PaymentWebhookEvent e WHERE e.eventId = :eventId")
    Optional<Long> findIdByEventId(@Param("eventId") String eventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM PaymentWebhookEvent e WHERE e.id = :id")
    Optional<PaymentWebhookEvent> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM PaymentWebhookEvent e WHERE e.eventId = :eventId")
    Optional<PaymentWebhookEvent> findByEventIdForUpdate(@Param("eventId") String eventId);

    List<PaymentWebhookEvent> findAllByOrderByCreatedAtDesc();

    List<PaymentWebhookEvent> findByGatewayOrderIdOrderByCreatedAtDesc(String gatewayOrderId);
}
