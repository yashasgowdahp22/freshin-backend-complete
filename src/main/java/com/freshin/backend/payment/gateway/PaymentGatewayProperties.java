package com.freshin.backend.payment.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import lombok.Getter;
import lombok.Setter;

/**
 * Externalized configuration for the payment gateway provider boundary (sandbox-only by default).
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.payment")
public class PaymentGatewayProperties {

    private String gatewayProvider = "";

    private String environment = "SANDBOX";

    private String gatewayKeyId = "";

    private String gatewayKeySecret = "";

    private String webhookSecret = "";

    private long initiationLeaseSeconds = 30L;

    private long initiationWaitTimeoutMs = 20000L;

    private int recoveryReprobeCount = 2;

    private long recoveryReprobeDelayMs = 250L;

    private CashfreeProperties cashfree = new CashfreeProperties();

    public long resolveEffectiveInitiationLeaseSeconds() {
        long connectSec = (Math.max(1000L, cashfree.getConnectTimeoutMs()) + 999L) / 1000L;
        long readSec = (Math.max(1000L, cashfree.getReadTimeoutMs()) + 999L) / 1000L;
        long minSafeLeaseSec = connectSec + readSec + 5L;
        return Math.max(initiationLeaseSeconds, minSafeLeaseSec);
    }

    public long resolveEffectiveInitiationWaitTimeoutMs() {
        long combinedHttpMs = Math.max(1000L, cashfree.getConnectTimeoutMs())
                + Math.max(1000L, cashfree.getReadTimeoutMs());
        long maxSafeWaitMs = Math.max(1000L, resolveEffectiveInitiationLeaseSeconds() * 1000L - 2000L);
        long minSafeWaitMs = Math.min(maxSafeWaitMs, combinedHttpMs + 1000L);
        long aligned = Math.max(initiationWaitTimeoutMs, minSafeWaitMs);
        return Math.min(aligned, maxSafeWaitMs);
    }

    @Getter
    @Setter
    public static class CashfreeProperties {
        private String baseUrl = "https://sandbox.cashfree.com/pg";
        private String apiVersion = "2025-01-01";
        private int connectTimeoutMs = 5000;
        private int readTimeoutMs = 10000;
        private int sessionExpiryMinutes = 30;
        private String defaultReturnUrl = "";
        private String defaultNotifyUrl = "";
        private long webhookTimestampToleranceSeconds = 0L;
        private long webhookProcessingStaleSeconds = 120L;
    }
}
