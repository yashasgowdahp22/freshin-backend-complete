package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class PaymentAttemptResponseDTO {

    private Long id;
    private Long paymentId;
    private Long orderId;
    private String gatewayName;
    private String gatewayOrderId;
    private String gatewayPaymentId;
    private String status;
    private BigDecimal amount;
    private String currency;
    private String paymentGroup;
    private String paymentMethodDetails;
    private String bankReference;
    private String errorCode;
    private String errorDescription;
    private String errorReason;
    private String errorSource;
    private String paymentMessage;
    private LocalDateTime gatewayPaymentTime;
    private LocalDateTime gatewayCompletionTime;
    private LocalDateTime createdAt;
}
