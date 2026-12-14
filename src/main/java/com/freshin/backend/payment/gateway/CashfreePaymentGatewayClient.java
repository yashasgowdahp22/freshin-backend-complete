package com.freshin.backend.payment.gateway;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freshin.backend.exception.PaymentProcessingException;

/**
 * Cashfree Sandbox REST adapter implementing provider-neutral gateway operations.
 */
@Component
public class CashfreePaymentGatewayClient implements PaymentGatewayClient {

    private static final Logger log = LoggerFactory.getLogger(CashfreePaymentGatewayClient.class);
    public static final String PROVIDER_CASHFREE = "CASHFREE";

    private final PaymentGatewayProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public CashfreePaymentGatewayClient(PaymentGatewayProperties properties) {
        this.properties = properties;
        this.objectMapper = new ObjectMapper().findAndRegisterModules();
        int connectTimeout = Math.max(1000, properties.getCashfree().getConnectTimeoutMs());
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeout))
                .build();
    }

    @Override
    public String getProviderName() {
        return PROVIDER_CASHFREE;
    }

    @Override
    public boolean isSandboxOnlyEnforced() {
        return "SANDBOX".equalsIgnoreCase(trim(properties.getEnvironment()));
    }

    @Override
    public GatewayOrderSession createOrder(GatewayCreateOrderRequest request) {
        validateSandboxAndCredentials();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("order_id", request.gatewayOrderId());
        body.put("order_amount", request.amount().setScale(2, RoundingMode.HALF_UP));
        body.put("order_currency", request.currency() != null ? request.currency() : "INR");
        if (request.expiryTime() != null) {
            body.put("order_expiry_time", DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(request.expiryTime()));
        }
        if (request.orderNote() != null && !request.orderNote().isBlank()) {
            body.put("order_note", request.orderNote());
        }

        Map<String, Object> customerDetails = new LinkedHashMap<>();
        customerDetails.put("customer_id", request.customerId());
        if (request.customerName() != null && !request.customerName().isBlank()) {
            customerDetails.put("customer_name", request.customerName());
        }
        if (request.customerEmail() != null && !request.customerEmail().isBlank()) {
            customerDetails.put("customer_email", request.customerEmail());
        }
        customerDetails.put("customer_phone", request.customerPhone());
        body.put("customer_details", customerDetails);

        Map<String, Object> orderMeta = new LinkedHashMap<>();
        if (request.returnUrl() != null && !request.returnUrl().isBlank()) {
            orderMeta.put("return_url", validateCallbackUrl("returnUrl", request.returnUrl()));
        }
        if (request.notifyUrl() != null && !request.notifyUrl().isBlank()) {
            orderMeta.put("notify_url", validateCallbackUrl("notifyUrl", request.notifyUrl()));
        }
        if (request.paymentMethodsFilter() != null && !request.paymentMethodsFilter().isBlank()) {
            orderMeta.put("payment_methods", request.paymentMethodsFilter().trim());
        }
        if (!orderMeta.isEmpty()) {
            body.put("order_meta", orderMeta);
        }

        String idempotencyKey = UUID.nameUUIDFromBytes(
                ("create:" + request.gatewayOrderId()).getBytes(StandardCharsets.UTF_8)).toString();
        JsonNode root = sendRequest("POST", "/orders", serializeJson(body), idempotencyKey);

        String cfOrderId = textOrNull(root, "cf_order_id");
        String orderId = textOrNull(root, "order_id");
        String sessionId = textOrNull(root, "payment_session_id");
        String orderStatus = textOrNull(root, "order_status");
        BigDecimal orderAmount = decimalOrNull(root, "order_amount");
        String orderCurrency = textOrNull(root, "order_currency");
        LocalDateTime expiresAt = parseDateTime(textOrNull(root, "order_expiry_time"));

        if (orderId == null || sessionId == null) {
            throw new PaymentProcessingException(
                    HttpStatus.BAD_GATEWAY,
                    "Cashfree order creation response is missing order_id or payment_session_id");
        }

        return new GatewayOrderSession(
                PROVIDER_CASHFREE,
                "SANDBOX",
                orderId,
                cfOrderId,
                sessionId,
                orderStatus != null ? orderStatus : "ACTIVE",
                orderAmount,
                orderCurrency != null ? orderCurrency : "INR",
                expiresAt);
    }

    @Override
    public GatewayOrderStatus fetchOrder(String gatewayOrderId) {
        validateSandboxAndCredentials();
        String encodedOrderId = URLEncoder.encode(gatewayOrderId, StandardCharsets.UTF_8);
        JsonNode root = sendRequest("GET", "/orders/" + encodedOrderId, null, null);

        return new GatewayOrderStatus(
                textOrNull(root, "order_id"),
                textOrNull(root, "cf_order_id"),
                textOrNull(root, "payment_session_id"),
                textOrNull(root, "order_status"),
                decimalOrNull(root, "order_amount"),
                textOrNull(root, "order_currency"),
                parseDateTime(textOrNull(root, "order_expiry_time")));
    }

    @Override
    public List<GatewayPaymentAttemptData> fetchOrderPayments(String gatewayOrderId) {
        validateSandboxAndCredentials();
        String encodedOrderId = URLEncoder.encode(gatewayOrderId, StandardCharsets.UTF_8);
        JsonNode root = sendRequest("GET", "/orders/" + encodedOrderId + "/payments", null, null);

        if (!root.isArray()) {
            return List.of();
        }

        List<GatewayPaymentAttemptData> attempts = new ArrayList<>();
        for (JsonNode item : root) {
            String cfPaymentId = textOrNull(item, "cf_payment_id");
            if (cfPaymentId == null) {
                continue;
            }
            BigDecimal amount = decimalOrNull(item, "payment_amount");
            if (amount == null) {
                amount = decimalOrNull(item, "order_amount");
            }
            JsonNode errorDetails = item.path("error_details");
            attempts.add(new GatewayPaymentAttemptData(
                    firstNonBlank(textOrNull(item, "order_id"), gatewayOrderId),
                    cfPaymentId,
                    normalizeGatewayStatus(textOrNull(item, "payment_status")),
                    amount,
                    firstNonBlank(textOrNull(item, "payment_currency"), "INR"),
                    textOrNull(item, "payment_group"),
                    summarizePaymentMethod(item.path("payment_method")),
                    textOrNull(item, "bank_reference"),
                    textOrNull(errorDetails, "error_code"),
                    truncate(textOrNull(errorDetails, "error_description"), 500),
                    truncate(textOrNull(errorDetails, "error_reason"), 200),
                    textOrNull(errorDetails, "error_source"),
                    truncate(textOrNull(item, "payment_message"), 500),
                    parseDateTime(textOrNull(item, "payment_time")),
                    parseDateTime(textOrNull(item, "payment_completion_time"))));
        }
        return attempts;
    }

    @Override
    public boolean verifyWebhookSignature(String rawBody, Map<String, String> headers) {
        if (rawBody == null || headers == null) {
            return false;
        }
        String secret = resolveWebhookVerificationSecret();
        if (secret.isBlank()) {
            return false;
        }

        String timestamp = findHeaderIgnoreCase(headers, "x-webhook-timestamp");
        String signature = findHeaderIgnoreCase(headers, "x-webhook-signature");
        if (timestamp == null || timestamp.isBlank() || signature == null || signature.isBlank()) {
            return false;
        }

        long toleranceSeconds = properties.getCashfree().getWebhookTimestampToleranceSeconds();
        if (toleranceSeconds > 0 && !isTimestampWithinTolerance(timestamp.trim(), toleranceSeconds)) {
            return false;
        }

        String signedPayload = timestamp.trim() + rawBody;
        String computedBase64 = computeHmacSha256Base64(signedPayload, secret);
        byte[] expectedBytes = computedBase64.getBytes(StandardCharsets.UTF_8);
        byte[] providedBytes = signature.trim().getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedBytes, providedBytes);
    }

    @Override
    public GatewayWebhookNotification parseWebhook(String rawBody, Map<String, String> headers) {
        if (rawBody == null || rawBody.isBlank()) {
            throw new PaymentProcessingException(HttpStatus.BAD_REQUEST, "Webhook request body is empty");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(rawBody);
        } catch (JsonProcessingException ex) {
            throw new PaymentProcessingException(HttpStatus.BAD_REQUEST, "Invalid webhook JSON payload");
        }

        String eventType = firstNonBlank(textOrNull(root, "type"), "UNKNOWN");
        String eventTimeRaw = textOrNull(root, "event_time");
        LocalDateTime eventTime = parseDateTime(eventTimeRaw);

        JsonNode data = root.path("data");
        JsonNode orderNode = data.path("order");
        JsonNode paymentNode = data.path("payment");
        JsonNode errorNode = !data.path("error_details").isMissingNode() && !data.path("error_details").isNull()
                ? data.path("error_details")
                : paymentNode.path("error_details");

        String orderId = textOrNull(orderNode, "order_id");
        String cfPaymentId = textOrNull(paymentNode, "cf_payment_id");
        String paymentStatus = normalizeGatewayStatus(textOrNull(paymentNode, "payment_status"));
        if (paymentStatus == null) {
            paymentStatus = deriveStatusFromEventType(eventType);
        }

        BigDecimal amount = decimalOrNull(paymentNode, "payment_amount");
        if (amount == null) {
            amount = decimalOrNull(orderNode, "order_amount");
        }
        String currency = firstNonBlank(
                textOrNull(paymentNode, "payment_currency"),
                textOrNull(orderNode, "order_currency"),
                "INR");

        String idempotencyHeader = findHeaderIgnoreCase(headers, "x-idempotency-key");
        String eventId = deriveEventId(
                idempotencyHeader, eventType, orderId, cfPaymentId, paymentStatus, eventTimeRaw, rawBody);

        String timestampHeader = findHeaderIgnoreCase(headers, "x-webhook-timestamp");

        GatewayPaymentAttemptData attemptData = null;
        if (orderId != null && cfPaymentId != null && paymentStatus != null && amount != null) {
            attemptData = new GatewayPaymentAttemptData(
                    orderId,
                    cfPaymentId,
                    paymentStatus,
                    amount,
                    currency,
                    textOrNull(paymentNode, "payment_group"),
                    summarizePaymentMethod(paymentNode.path("payment_method")),
                    textOrNull(paymentNode, "bank_reference"),
                    textOrNull(errorNode, "error_code"),
                    truncate(textOrNull(errorNode, "error_description"), 500),
                    truncate(textOrNull(errorNode, "error_reason"), 200),
                    textOrNull(errorNode, "error_source"),
                    truncate(textOrNull(paymentNode, "payment_message"), 500),
                    parseDateTime(textOrNull(paymentNode, "payment_time")),
                    parseDateTime(firstNonBlank(textOrNull(paymentNode, "payment_completion_time"), eventTimeRaw)));
        }

        return new GatewayWebhookNotification(
                PROVIDER_CASHFREE,
                eventId,
                eventType,
                orderId,
                cfPaymentId,
                timestampHeader,
                eventTime,
                attemptData);
    }

    public static String computeHmacSha256Base64(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secretKey = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(secretKey);
            byte[] hash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(hash);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 webhook signature", ex);
        }
    }

    private JsonNode sendRequest(String method, String path, String jsonBody, String idempotencyKey) {
        String baseUrl = trim(properties.getCashfree().getBaseUrl()).replaceAll("/+$", "");
        String targetUrl = baseUrl + path;

        int readTimeoutMs = Math.max(1000, properties.getCashfree().getReadTimeoutMs());
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(targetUrl))
                .timeout(Duration.ofMillis(readTimeoutMs))
                .header("Accept", "application/json")
                .header("x-api-version", trim(properties.getCashfree().getApiVersion()))
                .header("x-client-id", trim(properties.getGatewayKeyId()))
                .header("x-client-secret", trim(properties.getGatewayKeySecret()));

        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            builder.header("x-idempotency-key", idempotencyKey);
        }

        if ("POST".equals(method)) {
            builder.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        } else {
            builder.GET();
        }

        try {
            HttpResponse<String> response = httpClient.send(
                    builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int statusCode = response.statusCode();
            if (statusCode < 200 || statusCode >= 300) {
                log.warn("Cashfree sandbox API {} {} returned HTTP {}", method, path, statusCode);
                String errorCode = null;
                String errorType = null;
                if (response.body() != null && !response.body().isBlank()) {
                    try {
                        JsonNode errNode = objectMapper.readTree(response.body());
                        errorCode = textOrNull(errNode, "code");
                        errorType = textOrNull(errNode, "type");
                    } catch (JsonProcessingException ignored) {
                        // Ignore non-JSON error body cleanly
                    }
                }
                HttpStatus mappedStatus;
                if (statusCode == 404) {
                    mappedStatus = HttpStatus.NOT_FOUND;
                } else if (statusCode == 409) {
                    mappedStatus = HttpStatus.CONFLICT;
                } else if (statusCode == 400 || statusCode == 422) {
                    mappedStatus = HttpStatus.BAD_REQUEST;
                } else {
                    mappedStatus = HttpStatus.BAD_GATEWAY;
                }
                throw new PaymentProcessingException(
                        mappedStatus,
                        statusCode,
                        errorCode,
                        errorType,
                        "Payment gateway request failed with HTTP status " + statusCode
                                + (errorCode != null ? " (" + errorCode + ")" : ""));
            }
            return objectMapper.readTree(response.body());
        } catch (PaymentProcessingException ex) {
            throw ex;
        } catch (HttpTimeoutException ex) {
            log.warn("Cashfree sandbox API {} {} timed out: {}", method, path, ex.getMessage());
            throw new PaymentProcessingException(
                    HttpStatus.GATEWAY_TIMEOUT,
                    504,
                    "gateway_timeout",
                    "api_connection_error",
                    "Cashfree payment gateway request timed out");
        } catch (IOException ex) {
            log.warn("Cashfree sandbox API {} {} communication error: {}", method, path, ex.getMessage());
            throw new PaymentProcessingException(
                    HttpStatus.BAD_GATEWAY,
                    null,
                    "api_connection_error",
                    "api_connection_error",
                    "Unable to reach Cashfree payment gateway");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new PaymentProcessingException(HttpStatus.BAD_GATEWAY, "Cashfree payment gateway request interrupted");
        }
    }

    private void validateSandboxAndCredentials() {
        if (!isSandboxOnlyEnforced()) {
            throw new PaymentProcessingException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Only SANDBOX payment gateway mode is permitted in this build");
        }
        String rawBaseUrl = trim(properties.getCashfree().getBaseUrl());
        if (!isAllowedSandboxBaseUrl(rawBaseUrl)) {
            throw new PaymentProcessingException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Cashfree live API endpoints are blocked; configure sandbox URL");
        }
        if (trim(properties.getGatewayKeyId()).isBlank() || trim(properties.getGatewayKeySecret()).isBlank()) {
            throw new PaymentProcessingException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Cashfree sandbox credentials are not configured");
        }
    }

    private boolean isAllowedSandboxBaseUrl(String rawBaseUrl) {
        if (rawBaseUrl.isBlank()) {
            return false;
        }
        try {
            URI uri = new URI(rawBaseUrl);
            if (uri.getUserInfo() != null) {
                return false;
            }
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null) {
                return false;
            }
            if ("sandbox.cashfree.com".equalsIgnoreCase(host)) {
                return "https".equalsIgnoreCase(scheme);
            }
            if ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host)) {
                return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
            }
            return false;
        } catch (URISyntaxException ex) {
            return false;
        }
    }

    private String validateCallbackUrl(String fieldName, String rawUrl) {
        String trimmed = trim(rawUrl);
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if ((!lower.startsWith("https://") && !lower.startsWith("http://"))
                || trimmed.chars().anyMatch(Character::isWhitespace)) {
            throw new PaymentProcessingException(
                    HttpStatus.BAD_REQUEST,
                    fieldName + " must be a valid http or https URL");
        }
        String withoutScheme = trimmed.substring(trimmed.indexOf("://") + 3);
        int pathIdx = withoutScheme.indexOf('/');
        String authority = pathIdx >= 0 ? withoutScheme.substring(0, pathIdx) : withoutScheme;
        if (authority.isBlank() || authority.contains("@")) {
            throw new PaymentProcessingException(
                    HttpStatus.BAD_REQUEST,
                    fieldName + " must not contain invalid host or embedded credentials");
        }
        return trimmed;
    }

    private String resolveWebhookVerificationSecret() {
        String dedicated = trim(properties.getWebhookSecret());
        if (!dedicated.isBlank()) {
            return dedicated;
        }
        return trim(properties.getGatewayKeySecret());
    }

    private boolean isTimestampWithinTolerance(String timestampValue, long toleranceSeconds) {
        try {
            long parsed = Long.parseLong(timestampValue);
            long timestampMillis = timestampValue.length() <= 10 ? parsed * 1000L : parsed;
            long diffMillis = Math.abs(System.currentTimeMillis() - timestampMillis);
            return diffMillis <= toleranceSeconds * 1000L;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private String deriveEventId(
            String idempotencyHeader,
            String eventType,
            String orderId,
            String cfPaymentId,
            String paymentStatus,
            String eventTimeRaw,
            String rawBody) {
        if (idempotencyHeader != null && !idempotencyHeader.isBlank()) {
            return truncate("cf_idem_" + idempotencyHeader.trim(), 128);
        }
        if (orderId != null && cfPaymentId != null) {
            String keyMaterial = String.join("|",
                    eventType,
                    orderId,
                    cfPaymentId,
                    paymentStatus != null ? paymentStatus : "",
                    eventTimeRaw != null ? eventTimeRaw : "");
            return sha256Hex(keyMaterial);
        }
        return sha256Hex(rawBody);
    }

    private String serializeJson(Map<String, Object> body) {
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize Cashfree request payload", ex);
        }
    }

    private String summarizePaymentMethod(JsonNode methodNode) {
        if (methodNode == null || methodNode.isMissingNode() || methodNode.isNull()) {
            return null;
        }
        if (methodNode.has("upi")) {
            String channel = textOrNull(methodNode.path("upi"), "channel");
            return channel != null ? "upi:" + channel : "upi";
        }
        if (methodNode.has("card")) {
            JsonNode card = methodNode.path("card");
            String network = firstNonBlank(textOrNull(card, "card_network"), "card");
            String channel = textOrNull(card, "channel");
            return channel != null ? "card:" + network + ":" + channel : "card:" + network;
        }
        if (methodNode.has("netbanking")) {
            return "netbanking:" + firstNonBlank(textOrNull(methodNode.path("netbanking"), "netbanking_bank_name"), "");
        }
        if (methodNode.has("app")) {
            return "app:" + firstNonBlank(textOrNull(methodNode.path("app"), "provider"), "");
        }
        return null;
    }

    private String normalizeGatewayStatus(String raw) {
        if (raw == null) {
            return null;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        return upper.isEmpty() ? null : upper;
    }

    private String deriveStatusFromEventType(String eventType) {
        if ("PAYMENT_SUCCESS_WEBHOOK".equalsIgnoreCase(eventType)) {
            return "SUCCESS";
        }
        if ("PAYMENT_FAILED_WEBHOOK".equalsIgnoreCase(eventType)) {
            return "FAILED";
        }
        if ("PAYMENT_USER_DROPPED_WEBHOOK".equalsIgnoreCase(eventType)) {
            return "USER_DROPPED";
        }
        return null;
    }

    private LocalDateTime parseDateTime(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw.trim()).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDateTime.ofInstant(Instant.parse(raw.trim()), ZoneOffset.UTC);
            } catch (DateTimeParseException ignoredAgain) {
                try {
                    return LocalDateTime.parse(raw.trim());
                } catch (DateTimeParseException ex) {
                    return null;
                }
            }
        }
    }

    private String findHeaderIgnoreCase(Map<String, String> headers, String target) {
        if (headers == null) {
            return null;
        }
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(target)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private String textOrNull(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        String value = child.asText();
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private BigDecimal decimalOrNull(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        if (child.isNumber()) {
            return child.decimalValue();
        }
        try {
            return new BigDecimal(child.asText().trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute SHA-256 digest", ex);
        }
    }

    private String trim(String value) {
        return value != null ? value.trim() : "";
    }

    private String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return null;
    }

    private String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }
}
