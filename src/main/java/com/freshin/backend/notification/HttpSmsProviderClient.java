package com.freshin.backend.notification;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freshin.backend.config.NotificationProperties;

/**
 * Environment-configured HTTP SMS adapter for transactional SMS gateways without hardcoded credentials or URLs.
 */
@Component
public class HttpSmsProviderClient implements SmsProviderClient {

    private static final Logger log = LoggerFactory.getLogger(HttpSmsProviderClient.class);
    public static final String PROVIDER_NAME = "HTTP_SMS";

    private final NotificationProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public HttpSmsProviderClient(NotificationProperties properties) {
        this.properties = properties;
        this.objectMapper = new ObjectMapper().findAndRegisterModules();
        int connectTimeout = Math.max(1000, properties.getSms().getConnectTimeoutMs());
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeout))
                .build();
    }

    @Override
    public String getProviderName() {
        return PROVIDER_NAME;
    }

    @Override
    public boolean supports(String configuredProvider) {
        if (configuredProvider == null) {
            return false;
        }
        String normalized = configuredProvider.trim().toLowerCase(Locale.ROOT);
        return "http".equals(normalized)
                || "webhook".equals(normalized)
                || "http_sms".equals(normalized)
                || "generic".equals(normalized);
    }

    @Override
    public ChannelDeliveryOutcome sendSms(SmsMessageRequest request) {
        NotificationProperties.SmsConfig cfg = properties.getSms();
        if (isBlank(cfg.getApiUrl()) || (isBlank(cfg.getApiKey()) && isBlank(cfg.getAuthToken()))) {
            return ChannelDeliveryOutcome.permanentFailure(
                    PROVIDER_NAME,
                    "SMS provider API URL or credentials are not configured");
        }

        URI uri;
        try {
            uri = NotificationUrlValidator.parseValidatedHttpUri(cfg.getApiUrl(), "SMS provider API URL");
        } catch (IllegalArgumentException ex) {
            return ChannelDeliveryOutcome.permanentFailure(PROVIDER_NAME, ex.getMessage());
        }

        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("to", request.recipientE164());
            if (!isBlank(cfg.getSenderId())) {
                payload.put("senderId", cfg.getSenderId().trim());
            }
            payload.put("message", request.messageBody());
            payload.put("type", request.notificationType().name());
            payload.put("eventKey", request.eventKey());

            String json = objectMapper.writeValueAsString(payload);
            int readTimeout = Math.max(1000, cfg.getReadTimeoutMs());
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(uri)
                    .timeout(Duration.ofMillis(readTimeout))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));

            if (!isBlank(cfg.getAuthToken())) {
                builder.header("Authorization", "Bearer " + cfg.getAuthToken().trim());
            }
            if (!isBlank(cfg.getApiKey())) {
                builder.header("X-API-Key", cfg.getApiKey().trim());
            }

            HttpResponse<String> response = httpClient.send(
                    builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int statusCode = response.statusCode();
            if (statusCode >= 200 && statusCode < 300) {
                String refId = extractReferenceId(response.body());
                log.info("HTTP SMS accepted deliveryId={} type={} statusCode={} ref={}",
                        request.deliveryId(), request.notificationType(), statusCode, refId);
                return ChannelDeliveryOutcome.accepted(PROVIDER_NAME, refId);
            }

            boolean retryable = statusCode == 429 || statusCode >= 500;
            String reason = "SMS provider returned HTTP " + statusCode;
            log.warn("HTTP SMS failed deliveryId={} type={} statusCode={} retryable={}",
                    request.deliveryId(), request.notificationType(), statusCode, retryable);
            return retryable
                    ? ChannelDeliveryOutcome.temporaryFailure(PROVIDER_NAME, reason)
                    : ChannelDeliveryOutcome.permanentFailure(PROVIDER_NAME, reason);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return ChannelDeliveryOutcome.temporaryFailure(PROVIDER_NAME, "SMS provider request interrupted");
        } catch (IOException ex) {
            log.warn("HTTP SMS I/O failure deliveryId={} type={}: {}",
                    request.deliveryId(), request.notificationType(), ex.getClass().getSimpleName());
            return ChannelDeliveryOutcome.temporaryFailure(
                    PROVIDER_NAME, "SMS provider network/timeout failure");
        }
    }

    private String extractReferenceId(String body) {
        if (isBlank(body)) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            for (String field : new String[] { "messageId", "requestId", "sid", "id" }) {
                JsonNode node = root.get(field);
                if (node != null && !node.isNull() && !node.asText("").isBlank()) {
                    return node.asText();
                }
            }
        } catch (IOException ignored) {
            // Non-JSON or unexpected acknowledgement body still succeeded cleanly
        }
        return null;
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
