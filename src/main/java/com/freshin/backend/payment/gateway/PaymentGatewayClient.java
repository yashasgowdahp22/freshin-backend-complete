package com.freshin.backend.payment.gateway;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Provider-neutral payment gateway abstraction so payment processors can be swapped via configuration.
 */
public interface PaymentGatewayClient {

    String getProviderName();

    boolean isSandboxOnlyEnforced();

    GatewayOrderSession createOrder(GatewayCreateOrderRequest request);

    GatewayOrderStatus fetchOrder(String gatewayOrderId);

    List<GatewayPaymentAttemptData> fetchOrderPayments(String gatewayOrderId);

    boolean verifyWebhookSignature(String rawBody, Map<String, String> headers);

    GatewayWebhookNotification parseWebhook(String rawBody, Map<String, String> headers);

    record GatewayCreateOrderRequest(
            String gatewayOrderId,
            BigDecimal amount,
            String currency,
            String customerId,
            String customerName,
            String customerEmail,
            String customerPhone,
            String returnUrl,
            String notifyUrl,
            String paymentMethodsFilter,
            OffsetDateTime expiryTime,
            String orderNote) {
    }

    record GatewayOrderSession(
            String providerName,
            String environment,
            String gatewayOrderId,
            String gatewayCfOrderId,
            String paymentSessionId,
            String orderStatus,
            BigDecimal orderAmount,
            String orderCurrency,
            LocalDateTime sessionExpiresAt) {
    }

    record GatewayOrderStatus(
            String gatewayOrderId,
            String gatewayCfOrderId,
            String paymentSessionId,
            String orderStatus,
            BigDecimal orderAmount,
            String orderCurrency,
            LocalDateTime sessionExpiresAt) {
    }

    record GatewayPaymentAttemptData(
            String gatewayOrderId,
            String gatewayPaymentId,
            String status,
            BigDecimal amount,
            String currency,
            String paymentGroup,
            String paymentMethodDetails,
            String bankReference,
            String errorCode,
            String errorDescription,
            String errorReason,
            String errorSource,
            String paymentMessage,
            LocalDateTime paymentTime,
            LocalDateTime completionTime) {
    }

    record GatewayWebhookNotification(
            String providerName,
            String eventId,
            String eventType,
            String gatewayOrderId,
            String gatewayPaymentId,
            String webhookTimestamp,
            LocalDateTime eventTime,
            GatewayPaymentAttemptData attemptData) {
    }
}
