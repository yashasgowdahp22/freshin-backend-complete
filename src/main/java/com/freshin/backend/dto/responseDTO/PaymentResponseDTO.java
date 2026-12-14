
package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class PaymentResponseDTO {

    private Long id;

    private Long orderId;

    private BigDecimal amount;

    private String currency;

    private String environment;

    private String paymentMethod;

    private String status;

    private String orderStatus;

    private String orderPaymentStatus;

    private String upiApp;

    private String upiId;

    private String gatewayName;

    private String gatewayOrderId;

    private String gatewayCfOrderId;

    private String paymentSessionId;

    private LocalDateTime sessionExpiresAt;

    private String gatewayPaymentId;

    private Boolean verified;

    private LocalDateTime verifiedAt;

    private Boolean needsReconciliation;

    private String reconciliationReason;

    private String failureReason;

    private List<PaymentAttemptResponseDTO> attempts;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
