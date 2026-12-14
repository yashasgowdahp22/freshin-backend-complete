package com.freshin.backend.notification;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freshin.backend.config.NotificationProperties;

/**
 * Environment-configured WhatsApp Cloud API / HTTP template adapter without hardcoded credentials or URLs.
 */
@Component
public class HttpWhatsAppProviderClient implements WhatsAppProviderClient {

    private static final Logger log = LoggerFactory.getLogger(HttpWhatsAppProviderClient.class);
    public static final String PROVIDER_NAME = "META_WHATSAPP";

    private final NotificationProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public HttpWhatsAppProviderClient(NotificationProperties properties) {
        this.properties = properties;
        this.objectMapper = new ObjectMapper().findAndRegisterModules();
        int connectTimeout = Math.max(1000, properties.getWhatsapp().getConnectTimeoutMs());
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
        return "meta".equals(normalized)
                || "meta_whatsapp".equals(normalized)
                || "http".equals(normalized)
                || "webhook".equals(normalized);
    }

    @Override
    public ChannelDeliveryOutcome sendTemplateMessage(WhatsAppTemplateRequest request) {
        NotificationProperties.WhatsAppConfig cfg = properties.getWhatsapp();
        if (isBlank(cfg.getAccessToken())) {
            return ChannelDeliveryOutcome.permanentFailure(
                    PROVIDER_NAME,
                    "WhatsApp provider access token is not configured");
        }
        if (isBlank(request.templateName())) {
            return ChannelDeliveryOutcome.permanentFailure(
                    PROVIDER_NAME,
                    "Approved WhatsApp template name is missing");
        }

        URI uri;
        try {
            uri = resolveEndpointUri(cfg);
        } catch (IllegalArgumentException ex) {
            return ChannelDeliveryOutcome.permanentFailure(PROVIDER_NAME, ex.getMessage());
        }

        try {
            String recipientNumber = request.recipientE164() != null && request.recipientE164().startsWith("+")
                    ? request.recipientE164().substring(1)
                    : request.recipientE164();

            List<Map<String, Object>> parameters = new ArrayList<>();
            if (request.templateParameters() != null) {
                for (String value : request.templateParameters()) {
                    parameters.add(Map.of("type", "text", "text", value != null ? value : ""));
                }
            }

            Map<String, Object> templatePayload = new LinkedHashMap<>();
            templatePayload.put("name", request.templateName().trim());
            templatePayload.put("language", Map.of("code",
                    !isBlank(request.languageCode()) ? request.languageCode().trim() : "en"));
            if (!parameters.isEmpty()) {
                templatePayload.put("components", List.of(Map.of(
                        "type", "body",
                        "parameters", parameters)));
            }

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("messaging_product", "whatsapp");
            body.put("recipient_type", "individual");
            body.put("to", recipientNumber);
            body.put("type", "template");
            body.put("template", templatePayload);

            String json = objectMapper.writeValueAsString(body);
            int readTimeout = Math.max(1000, cfg.getReadTimeoutMs());
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(uri)
                    .timeout(Duration.ofMillis(readTimeout))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + cfg.getAccessToken().trim())
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(
                    httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int statusCode = response.statusCode();
            if (statusCode >= 200 && statusCode < 300) {
                String refId = extractMessageId(response.body());
                log.info("WhatsApp template accepted deliveryId={} type={} template={} statusCode={} ref={}",
                        request.deliveryId(), request.notificationType(), request.templateName(), statusCode, refId);
                return ChannelDeliveryOutcome.accepted(PROVIDER_NAME, refId);
            }

            boolean retryable = statusCode == 429 || statusCode >= 500;
            String reason = "WhatsApp provider returned HTTP " + statusCode;
            log.warn("WhatsApp template failed deliveryId={} type={} statusCode={} retryable={}",
                    request.deliveryId(), request.notificationType(), statusCode, retryable);
            return retryable
                    ? ChannelDeliveryOutcome.temporaryFailure(PROVIDER_NAME, reason)
                    : ChannelDeliveryOutcome.permanentFailure(PROVIDER_NAME, reason);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return ChannelDeliveryOutcome.temporaryFailure(PROVIDER_NAME, "WhatsApp provider request interrupted");
        } catch (IOException ex) {
            log.warn("WhatsApp I/O failure deliveryId={} type={}: {}",
                    request.deliveryId(), request.notificationType(), ex.getClass().getSimpleName());
            return ChannelDeliveryOutcome.temporaryFailure(
                    PROVIDER_NAME, "WhatsApp provider network/timeout failure");
        }
    }

    private URI resolveEndpointUri(NotificationProperties.WhatsAppConfig cfg) {
        if (!isBlank(cfg.getApiUrl())) {
            return NotificationUrlValidator.parseValidatedHttpUri(cfg.getApiUrl(), "WhatsApp provider API URL");
        }
        if (isBlank(cfg.getPhoneNumberId())) {
            throw new IllegalArgumentException(
                    "WhatsApp provider API URL or Phone Number ID is not configured");
        }
        String rawPhoneId = cfg.getPhoneNumberId().trim();
        if (!rawPhoneId.matches("^[A-Za-z0-9._-]+$")) {
            throw new IllegalArgumentException("WhatsApp Phone Number ID contains invalid characters");
        }
        String baseUrl = !isBlank(cfg.getBaseUrl()) ? cfg.getBaseUrl().trim() : "https://graph.facebook.com";
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        String version = !isBlank(cfg.getApiVersion()) ? cfg.getApiVersion().trim() : "v20.0";
        if (!version.matches("^[A-Za-z0-9._-]+$")) {
            throw new IllegalArgumentException("WhatsApp API version contains invalid characters");
        }
        while (version.startsWith("/")) {
            version = version.substring(1);
        }
        return NotificationUrlValidator.parseValidatedHttpUri(
                baseUrl + "/" + version + "/" + rawPhoneId + "/messages",
                "WhatsApp provider endpoint URL");
    }

    private String extractMessageId(String body) {
        if (isBlank(body)) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode messages = root.get("messages");
            if (messages != null && messages.isArray() && !messages.isEmpty()) {
                JsonNode idNode = messages.get(0).get("id");
                if (idNode != null && !idNode.asText("").isBlank()) {
                    return idNode.asText();
                }
            }
            JsonNode directId = root.get("id");
            if (directId != null && !directId.asText("").isBlank()) {
                return directId.asText();
            }
        } catch (IOException ignored) {
            // Non-JSON acknowledgement body still succeeded
        }
        return null;
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
