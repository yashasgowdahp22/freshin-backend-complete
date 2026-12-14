package com.freshin.backend.notification;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Development and automated-test WhatsApp adapter that simulates approved template acceptance without live sends.
 */
@Component
public class MockWhatsAppProviderClient implements WhatsAppProviderClient {

    private static final Logger log = LoggerFactory.getLogger(MockWhatsAppProviderClient.class);
    public static final String PROVIDER_NAME = "MOCK_WHATSAPP";

    @Override
    public String getProviderName() {
        return PROVIDER_NAME;
    }

    @Override
    public boolean supports(String configuredProvider) {
        return configuredProvider == null
                || configuredProvider.isBlank()
                || "mock".equalsIgnoreCase(configuredProvider.trim())
                || PROVIDER_NAME.equalsIgnoreCase(configuredProvider.trim());
    }

    @Override
    public ChannelDeliveryOutcome sendTemplateMessage(WhatsAppTemplateRequest request) {
        if (request.templateName() == null || request.templateName().isBlank()) {
            return ChannelDeliveryOutcome.permanentFailure(
                    PROVIDER_NAME, "Approved WhatsApp template name is required");
        }
        String referenceId = "mock_wa_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        log.info("Mock WhatsApp accepted deliveryId={} type={} template={} eventKey={} ref={}",
                request.deliveryId(),
                request.notificationType(),
                request.templateName(),
                request.eventKey(),
                referenceId);
        return ChannelDeliveryOutcome.accepted(PROVIDER_NAME, referenceId);
    }
}
