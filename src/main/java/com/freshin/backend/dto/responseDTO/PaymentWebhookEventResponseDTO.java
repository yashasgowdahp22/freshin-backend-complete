package com.freshin.backend.dto.responseDTO;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class PaymentWebhookEventResponseDTO {

    private Long id;
    private String gatewayName;
    private String eventId;
    private String eventType;
    private String gatewayOrderId;
    private String gatewayPaymentId;
    private Long paymentId;
    private Long orderId;
    private Boolean signatureVerified;
    private String processingStatus;
    private String errorMessage;
    private LocalDateTime eventTime;
    private LocalDateTime processedAt;
    private LocalDateTime createdAt;
}
