package com.freshin.backend.notification;

import com.freshin.backend.entity.NotificationType;

/**
 * Provider-neutral outbound SMS delivery contract.
 */
public interface SmsProviderClient {

    String getProviderName();

    boolean supports(String configuredProvider);

    ChannelDeliveryOutcome sendSms(SmsMessageRequest request);

    record SmsMessageRequest(
            Long deliveryId,
            String eventKey,
            NotificationType notificationType,
            String recipientE164,
            String messageBody) {
    }
}
