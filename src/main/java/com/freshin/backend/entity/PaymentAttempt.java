package com.freshin.backend.entity;

import java.math.BigDecimal;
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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Individual gateway payment attempt (e.g., Cashfree cf_payment_id) belonging to a Fresh.in Payment session.
 */
@Entity
@Table(
    name = "payment_attempts",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_pa_gateway_payment_id", columnNames = "gateway_payment_id")
    },
    indexes = {
        @Index(name = "idx_pa_payment_created", columnList = "payment_id, created_at"),
        @Index(name = "idx_pa_order_status", columnList = "order_id, status")
    }
)
@Getter
@Setter
@NoArgsConstructor
public class PaymentAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
        name = "payment_id",
        nullable = false,
        foreignKey = @ForeignKey(name = "fk_pa_payment")
    )
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Payment payment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
        name = "order_id",
        nullable = false,
        foreignKey = @ForeignKey(name = "fk_pa_order")
    )
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Order order;

    @Column(name = "gateway_name", nullable = false, length = 50)
    private String gatewayName;

    @Column(name = "gateway_order_id", nullable = false, length = 150)
    private String gatewayOrderId;

    @Column(name = "gateway_payment_id", nullable = false, length = 150)
    private String gatewayPaymentId;

    @Column(nullable = false, length = 30)
    private String status;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 10)
    private String currency = "INR";

    @Column(name = "payment_group", length = 50)
    private String paymentGroup;

    @Column(name = "payment_method_details", length = 255)
    private String paymentMethodDetails;

    @Column(name = "bank_reference", length = 150)
    private String bankReference;

    @Column(name = "error_code", length = 100)
    private String errorCode;

    @Column(name = "error_description", length = 500)
    private String errorDescription;

    @Column(name = "error_reason", length = 200)
    private String errorReason;

    @Column(name = "error_source", length = 100)
    private String errorSource;

    @Column(name = "payment_message", length = 500)
    private String paymentMessage;

    @JdbcType(UtcTimestampJdbcType.class)
    @Column(name = "gateway_payment_time")
    private LocalDateTime gatewayPaymentTime;

    @JdbcType(UtcTimestampJdbcType.class)
    @Column(name = "gateway_completion_time")
    private LocalDateTime gatewayCompletionTime;

    @JdbcType(UtcTimestampJdbcType.class)
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @JdbcType(UtcTimestampJdbcType.class)
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = now;
        }
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now(ZoneOffset.UTC);
    }
}
