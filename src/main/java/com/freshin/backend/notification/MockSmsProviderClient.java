package com.freshin.backend.notification;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Development and automated-test SMS adapter that simulates provider acceptance without sending real SMS messages.
 */
@Component
public class MockSmsProviderClient implements SmsProviderClient {

    private static final Logger log = LoggerFactory.getLogger(MockSmsProviderClient.class);
    public static final String PROVIDER_NAME = "MOCK_SMS";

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
    public ChannelDeliveryOutcome sendSms(SmsMessageRequest request) {
        String referenceId = "mock_sms_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        log.info("Mock SMS accepted deliveryId={} type={} eventKey={} ref={}",
                request.deliveryId(), request.notificationType(), request.eventKey(), referenceId);
        return ChannelDeliveryOutcome.accepted(PROVIDER_NAME, referenceId);
    }
}
