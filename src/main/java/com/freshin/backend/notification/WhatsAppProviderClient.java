package com.freshin.backend.notification;

import java.util.List;

import com.freshin.backend.entity.NotificationType;

/**
 * Provider-neutral outbound WhatsApp Business template delivery contract.
 */
public interface WhatsAppProviderClient {

    String getProviderName();

    boolean supports(String configuredProvider);

    ChannelDeliveryOutcome sendTemplateMessage(WhatsAppTemplateRequest request);

    record WhatsAppTemplateRequest(
            Long deliveryId,
            String eventKey,
            NotificationType notificationType,
            String recipientE164,
            String templateName,
            String languageCode,
            List<String> templateParameters) {
    }
}
