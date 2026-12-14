package com.freshin.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import lombok.Getter;
import lombok.Setter;

/**
 * Environment-driven system configuration for in-app, SMS, and WhatsApp notifications.
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.notifications")
public class NotificationProperties {

    private String defaultCountryCode = "+91";

    private boolean asyncDispatch = true;

    private int maxRetries = 3;

    private long initialRetryDelaySeconds = 30;

    private int retryBackoffMultiplier = 2;

    private final RetryConfig retry = new RetryConfig();

    private final InAppConfig inApp = new InAppConfig();

    private final SmsConfig sms = new SmsConfig();

    private final WhatsAppConfig whatsapp = new WhatsAppConfig();

    @Getter
    @Setter
    public static class RetryConfig {
        private boolean schedulerEnabled = false;
        private long fixedDelayMs = 30000;
        private long initialDelayMs = 15000;
        private long staleQueuedSeconds = 120;
        private long claimLeaseSeconds = 60;
    }

    @Getter
    @Setter
    public static class InAppConfig {
        private boolean enabled = true;
    }

    @Getter
    @Setter
    public static class SmsConfig {
        private boolean enabled = false;
        private String provider = "mock";
        private String apiUrl = "";
        private String apiKey = "";
        private String authToken = "";
        private String senderId = "";
        private int connectTimeoutMs = 3000;
        private int readTimeoutMs = 5000;
    }

    @Getter
    @Setter
    public static class WhatsAppConfig {
        private boolean enabled = false;
        private String provider = "mock";
        private String apiUrl = "";
        private String baseUrl = "https://graph.facebook.com";
        private String apiVersion = "v20.0";
        private String accessToken = "";
        private String phoneNumberId = "";
        private String businessAccountId = "";
        private String templateLanguage = "en";
        private int connectTimeoutMs = 3000;
        private int readTimeoutMs = 5000;
        private final TemplatesConfig templates = new TemplatesConfig();
    }

    @Getter
    @Setter
    public static class TemplatesConfig {
        private String orderPlaced = "freshin_order_placed";
        private String paymentSuccess = "freshin_payment_confirmed";
        private String paymentFailed = "freshin_payment_failed";
        private String orderDispatched = "freshin_order_dispatched";
        private String orderDelivered = "freshin_order_delivered";
        private String orderCancelled = "freshin_order_cancelled";
    }
}
