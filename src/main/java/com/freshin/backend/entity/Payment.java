
package com.freshin.backend.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcType;

@Entity
@Table(
    name = "payments",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_payment_gateway_order_id", columnNames = "gateway_order_id")
    },
    indexes = {
        @Index(name = "idx_payment_order", columnList = "order_id"),
        @Index(name = "idx_payment_order_status", columnList = "order_id, status"),
        @Index(name = "idx_payment_session_id", columnList = "payment_session_id")
    }
)
@Getter
@Setter
@NoArgsConstructor
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 10)
    private String currency = "INR";

    @Column(nullable = false, length = 20)
    private String environment = "SANDBOX";

    @Column(name = "payment_method", nullable = false, length = 30)
    private String paymentMethod;

    @Column(nullable = false, length = 30)
    private String status = "PENDING";

    @Column(name = "upi_app", length = 30)
    private String upiApp;

    @Column(name = "upi_id", length = 150)
    private String upiId;

    @Column(length = 100)
    private String gatewayName;

    @Column(name = "gateway_order_id", length = 150)
    private String gatewayOrderId;

    @Column(name = "gateway_cf_order_id", length = 100)
    private String gatewayCfOrderId;

    @Column(name = "payment_session_id", length = 255)
    private String paymentSessionId;

    @JdbcType(UtcTimestampJdbcType.class)
    @Column(name = "session_expires_at")
    private LocalDateTime sessionExpiresAt;

    @Column(name = "gateway_payment_id", length = 150)
    private String gatewayPaymentId;

    @Column(name = "gateway_signature", length = 150)
    private String gatewaySignature;

    @JdbcType(UtcTimestampJdbcType.class)
    @Column(name = "verified_at")
    private LocalDateTime verifiedAt;

    @Column(name = "needs_reconciliation", nullable = false)
    private Boolean needsReconciliation = false;

    @Column(name = "reconciliation_reason", length = 500)
    private String reconciliationReason;

    @Column(length = 500)
    private String failureReason;

    @JdbcType(UtcTimestampJdbcType.class)
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @JdbcType(UtcTimestampJdbcType.class)
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime utcNow = LocalDateTime.now(ZoneOffset.UTC);
        if (createdAt == null) {
            createdAt = utcNow.truncatedTo(ChronoUnit.SECONDS);
        } else {
            createdAt = createdAt.truncatedTo(ChronoUnit.SECONDS);
        }
        if (updatedAt == null) {
            updatedAt = utcNow;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now(ZoneOffset.UTC);
    }
}
