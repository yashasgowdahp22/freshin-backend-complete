package com.freshin.backend.entity;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.hibernate.annotations.JdbcType;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Audit and deduplication log for inbound gateway webhook notifications.
 */
@Entity
@Table(
    name = "payment_webhook_events",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_pwe_event_id", columnNames = "event_id")
    },
    indexes = {
        @Index(name = "idx_pwe_gateway_order", columnList = "gateway_order_id"),
        @Index(name = "idx_pwe_gateway_payment", columnList = "gateway_payment_id"),
        @Index(name = "idx_pwe_status_created", columnList = "processing_status, created_at")
    }
)
@Getter
@Setter
@NoArgsConstructor
public class PaymentWebhookEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "gateway_name", nullable = false, length = 50)
    private String gatewayName;

    @Column(name = "event_id", nullable = false, length = 128)
    private String eventId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(name = "gateway_order_id", length = 150)
    private String gatewayOrderId;

    @Column(name = "gateway_payment_id", length = 150)
    private String gatewayPaymentId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "payment_id",
        foreignKey = @ForeignKey(name = "fk_pwe_payment")
    )
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private Payment payment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "order_id",
        foreignKey = @ForeignKey(name = "fk_pwe_order")
    )
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private Order order;

    @Column(name = "webhook_timestamp", length = 50)
    private String webhookTimestamp;

    @Column(name = "signature_verified", nullable = false)
    private Boolean signatureVerified = false;

    @Column(name = "processing_status", nullable = false, length = 30)
    private String processingStatus;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "payload_hash", nullable = false, length = 64)
    private String payloadHash;

    @JdbcType(UtcTimestampJdbcType.class)
    @Column(name = "event_time")
    private LocalDateTime eventTime;

    @JdbcType(UtcTimestampJdbcType.class)
    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    @JdbcType(UtcTimestampJdbcType.class)
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now(ZoneOffset.UTC);
        }
    }
}
