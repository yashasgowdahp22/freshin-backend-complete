package com.freshin.backend.payment.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.freshin.backend.exception.PaymentProcessingException;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayCreateOrderRequest;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayOrderSession;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayOrderStatus;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayPaymentAttemptData;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayWebhookNotification;
import com.sun.net.httpserver.HttpServer;

class CashfreePaymentGatewayClientTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private PaymentGatewayProperties sandboxProperties(String baseUrl) {
        PaymentGatewayProperties props = new PaymentGatewayProperties();
        props.setGatewayProvider("CASHFREE");
        props.setEnvironment("SANDBOX");
        props.setGatewayKeyId("TEST_CF_APP_ID");
        props.setGatewayKeySecret("test_cf_secret_key_for_unit_tests");
        props.getCashfree().setBaseUrl(baseUrl);
        props.getCashfree().setApiVersion("2025-01-01");
        props.getCashfree().setConnectTimeoutMs(3000);
        props.getCashfree().setReadTimeoutMs(3000);
        props.getCashfree().setWebhookTimestampToleranceSeconds(300L);
        return props;
    }

    @Test
    void blocksLiveEnvironmentAndLiveBaseUrls() {
        PaymentGatewayProperties liveEnvProps = sandboxProperties("https://sandbox.cashfree.com/pg");
        liveEnvProps.setEnvironment("LIVE");
        CashfreePaymentGatewayClient liveEnvClient = new CashfreePaymentGatewayClient(liveEnvProps);

        assertThatThrownBy(() -> liveEnvClient.fetchOrder("cf_ord_1"))
                .isInstanceOf(PaymentProcessingException.class)
                .satisfies(ex -> assertThat(((PaymentProcessingException) ex).getStatus())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));

        PaymentGatewayProperties liveUrlProps = sandboxProperties("https://api.cashfree.com/pg");
        CashfreePaymentGatewayClient liveUrlClient = new CashfreePaymentGatewayClient(liveUrlProps);

        assertThatThrownBy(() -> liveUrlClient.fetchOrder("cf_ord_1"))
                .isInstanceOf(PaymentProcessingException.class)
                .satisfies(ex -> assertThat(((PaymentProcessingException) ex).getStatus())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    void createsFetchesOrderAndPaymentsAgainstCashfreeHttpStub() throws IOException {
        AtomicReference<String> seenApiVersion = new AtomicReference<>();
        AtomicReference<String> seenClientId = new AtomicReference<>();
        AtomicReference<String> seenIdempotencyKey = new AtomicReference<>();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pg/orders", exchange -> {
            seenApiVersion.set(exchange.getRequestHeaders().getFirst("x-api-version"));
            seenClientId.set(exchange.getRequestHeaders().getFirst("x-client-id"));
            seenIdempotencyKey.set(exchange.getRequestHeaders().getFirst("x-idempotency-key"));

            String path = exchange.getRequestURI().getPath();
            String responseJson;
            if ("POST".equals(exchange.getRequestMethod()) && path.equals("/pg/orders")) {
                responseJson = """
                        {
                          "cf_order_id": "2149460581",
                          "order_id": "cf_ord_10_abc123",
                          "order_status": "ACTIVE",
                          "order_amount": 350.00,
                          "order_currency": "INR",
                          "payment_session_id": "session_sandbox_xyz_123",
                          "order_expiry_time": "2026-12-31T18:02:46+05:30"
                        }
                        """;
            } else if ("GET".equals(exchange.getRequestMethod()) && path.equals("/pg/orders/cf_ord_10_abc123")) {
                responseJson = """
                        {
                          "cf_order_id": "2149460581",
                          "order_id": "cf_ord_10_abc123",
                          "order_status": "PAID",
                          "order_amount": 350.00,
                          "order_currency": "INR",
                          "payment_session_id": "session_sandbox_xyz_123",
                          "order_expiry_time": "2026-12-31T18:02:46+05:30"
                        }
                        """;
            } else {
                responseJson = """
                        [
                          {
                            "cf_payment_id": "4129256397",
                            "order_id": "cf_ord_10_abc123",
                            "payment_currency": "INR",
                            "payment_amount": 350.00,
                            "payment_group": "upi",
                            "payment_method": { "upi": { "channel": "intent" } },
                            "payment_time": "2026-12-10T12:15:06+05:30",
                            "payment_completion_time": "2026-12-10T12:15:30+05:30",
                            "payment_status": "SUCCESS",
                            "payment_message": "00::Transaction success",
                            "bank_reference": "UTR99887766"
                          }
                        ]
                        """;
            }
            byte[] bytes = responseJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/pg";
        CashfreePaymentGatewayClient client = new CashfreePaymentGatewayClient(sandboxProperties(baseUrl));

        GatewayOrderSession created = client.createOrder(new GatewayCreateOrderRequest(
                "cf_ord_10_abc123",
                new BigDecimal("350.00"),
                "INR",
                "cust_1",
                "Priya Nair",
                "priya@fresh.in",
                "9876543210",
                "http://localhost:8081/return",
                null,
                "upi",
                OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(30),
                "Fresh.in Order"));

        assertThat(seenApiVersion.get()).isEqualTo("2025-01-01");
        assertThat(seenClientId.get()).isEqualTo("TEST_CF_APP_ID");
        assertThat(seenIdempotencyKey.get()).isNotBlank();
        assertThat(created.paymentSessionId()).isEqualTo("session_sandbox_xyz_123");
        assertThat(created.gatewayCfOrderId()).isEqualTo("2149460581");
        assertThat(created.sessionExpiresAt()).isNotNull();

        GatewayOrderStatus status = client.fetchOrder("cf_ord_10_abc123");
        assertThat(status.orderStatus()).isEqualTo("PAID");

        List<GatewayPaymentAttemptData> attempts = client.fetchOrderPayments("cf_ord_10_abc123");
        assertThat(attempts).hasSize(1);
        assertThat(attempts.get(0).gatewayPaymentId()).isEqualTo("4129256397");
        assertThat(attempts.get(0).bankReference()).isEqualTo("UTR99887766");
        assertThat(attempts.get(0).paymentMethodDetails()).isEqualTo("upi:intent");
    }

    @Test
    void verifiesWebhookRawBodyHmacSignatureAndRejectsTamperingOrStaleTimestamp() {
        PaymentGatewayProperties props = sandboxProperties("https://sandbox.cashfree.com/pg");
        CashfreePaymentGatewayClient client = new CashfreePaymentGatewayClient(props);

        String rawPayload = """
                {"data":{"order":{"order_id":"cf_ord_1","order_amount":350.00,"order_currency":"INR"},"payment":{"cf_payment_id":"cf_pay_1","payment_status":"SUCCESS","payment_amount":350.00,"payment_currency":"INR"}},"type":"PAYMENT_SUCCESS_WEBHOOK","event_time":"2026-12-10T12:20:00+05:30"}
                """.trim();
        String nowTs = String.valueOf(System.currentTimeMillis());
        String validSig = CashfreePaymentGatewayClient.computeHmacSha256Base64(
                nowTs + rawPayload, props.getGatewayKeySecret());

        Map<String, String> validHeaders = Map.of(
                "x-webhook-timestamp", nowTs,
                "x-webhook-signature", validSig);
        assertThat(client.verifyWebhookSignature(rawPayload, validHeaders)).isTrue();

        // Modified whitespace/decimal must fail HMAC
        String tamperedPayload = rawPayload.replace("350.00", "350.0");
        assertThat(client.verifyWebhookSignature(tamperedPayload, validHeaders)).isFalse();

        // Default tolerance (0s) accepts delayed webhook retries while strictly verifying HMAC
        PaymentGatewayProperties zeroTolProps = sandboxProperties("https://sandbox.cashfree.com/pg");
        zeroTolProps.getCashfree().setWebhookTimestampToleranceSeconds(0L);
        CashfreePaymentGatewayClient defaultClient = new CashfreePaymentGatewayClient(zeroTolProps);
        String delayedTs = String.valueOf(System.currentTimeMillis() - 2_700_000L);
        String delayedSig = CashfreePaymentGatewayClient.computeHmacSha256Base64(
                delayedTs + rawPayload, zeroTolProps.getGatewayKeySecret());
        assertThat(defaultClient.verifyWebhookSignature(
                rawPayload,
                Map.of("x-webhook-timestamp", delayedTs, "x-webhook-signature", delayedSig))).isTrue();

        // Modified whitespace/decimal must still fail HMAC even when tolerance is 0
        assertThat(defaultClient.verifyWebhookSignature(
                tamperedPayload,
                Map.of("x-webhook-timestamp", delayedTs, "x-webhook-signature", delayedSig))).isFalse();

        // Explicit tolerance (>300s old) rejects stale timestamps when configured
        assertThat(client.verifyWebhookSignature(
                rawPayload,
                Map.of("x-webhook-timestamp", delayedTs, "x-webhook-signature", delayedSig))).isFalse();

        GatewayWebhookNotification parsed = client.parseWebhook(rawPayload, validHeaders);
        assertThat(parsed.eventType()).isEqualTo("PAYMENT_SUCCESS_WEBHOOK");
        assertThat(parsed.gatewayOrderId()).isEqualTo("cf_ord_1");
        assertThat(parsed.gatewayPaymentId()).isEqualTo("cf_pay_1");
        assertThat(parsed.eventId()).hasSize(64);
    }

    @Test
    void blocksUrlBypassTricksEmbeddedCredentialsAndUnsafeCallbackUrls() {
        List<String> disallowedUrls = List.of(
                "https://api.cashfree.com/pg?q=sandbox.cashfree.com",
                "https://evil-sandbox.cashfree.com/pg",
                "http://sandbox.cashfree.com/pg",
                "https://user:secret@sandbox.cashfree.com/pg");

        for (String badUrl : disallowedUrls) {
            CashfreePaymentGatewayClient client = new CashfreePaymentGatewayClient(sandboxProperties(badUrl));
            assertThatThrownBy(() -> client.fetchOrder("cf_ord_1"))
                    .isInstanceOf(PaymentProcessingException.class)
                    .satisfies(ex -> assertThat(((PaymentProcessingException) ex).getStatus())
                            .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        }

        CashfreePaymentGatewayClient safeClient = new CashfreePaymentGatewayClient(
                sandboxProperties("https://sandbox.cashfree.com/pg"));
        assertThatThrownBy(() -> safeClient.createOrder(new GatewayCreateOrderRequest(
                "cf_ord_bad_cb",
                new BigDecimal("100.00"),
                "INR",
                "cust_1",
                "Test User",
                "test@fresh.in",
                "9876543210",
                "javascript:alert(1)",
                null,
                "upi",
                OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(30),
                "Fresh.in Order")))
                .isInstanceOf(PaymentProcessingException.class)
                .satisfies(ex -> assertThat(((PaymentProcessingException) ex).getStatus())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void mapsGatewayTimeoutAndRateLimitOr5xxWithoutLeakingSecrets() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pg/orders", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.endsWith("/slow")) {
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            int status = path.endsWith("/ratelimit") ? 429 : 503;
            byte[] bytes = "{\"message\":\"upstream error\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/pg";
        PaymentGatewayProperties props = sandboxProperties(baseUrl);
        props.getCashfree().setReadTimeoutMs(200);
        CashfreePaymentGatewayClient client = new CashfreePaymentGatewayClient(props);

        assertThatThrownBy(() -> client.fetchOrder("slow"))
                .isInstanceOf(PaymentProcessingException.class)
                .satisfies(ex -> {
                    PaymentProcessingException pex = (PaymentProcessingException) ex;
                    assertThat(pex.getStatus()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
                    assertThat(pex.getMessage()).doesNotContain(props.getGatewayKeySecret());
                });

        assertThatThrownBy(() -> client.fetchOrder("ratelimit"))
                .isInstanceOf(PaymentProcessingException.class)
                .satisfies(ex -> {
                    PaymentProcessingException pex = (PaymentProcessingException) ex;
                    assertThat(pex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(pex.getUpstreamStatusCode()).isEqualTo(429);
                    assertThat(pex.getMessage()).contains("429");
                    assertThat(pex.getMessage()).doesNotContain(props.getGatewayKeySecret());
                });
    }

    @Test
    void classifies404NotFound409Conflict401AuthAndSendsIdenticalPayloadAndIdempotencyKey() throws IOException {
        java.util.List<String> capturedKeys = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.List<String> capturedBodies = new java.util.concurrent.CopyOnWriteArrayList<>();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pg/orders", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int status;
            String respJson;
            if ("GET".equals(method) && path.endsWith("/missing")) {
                status = 404;
                respJson = "{\"code\":\"order_not_found\",\"type\":\"invalid_request_error\",\"message\":\"Order not found\"}";
            } else if ("GET".equals(method) && path.endsWith("/unauth")) {
                status = 401;
                respJson = "{\"code\":\"authentication_error\",\"type\":\"authentication_error\",\"message\":\"Invalid keys\"}";
            } else if ("POST".equals(method)) {
                capturedKeys.add(exchange.getRequestHeaders().getFirst("x-idempotency-key"));
                capturedBodies.add(reqBody);
                if (capturedKeys.size() == 3) {
                    status = 409;
                    respJson = "{\"code\":\"order_already_exists\",\"type\":\"invalid_request_error\",\"message\":\"order with same id is already present\"}";
                } else {
                    status = 200;
                    respJson = """
                            {"cf_order_id":"cf_1","order_id":"cf_ord_idem_1","order_status":"ACTIVE","order_amount":250.00,"order_currency":"INR","payment_session_id":"sess_idem_1","order_expiry_time":"2026-12-12T10:00:00Z"}
                            """;
                }
            } else {
                status = 500;
                respJson = "{\"code\":\"internal_error\"}";
            }
            byte[] bytes = respJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/pg";
        CashfreePaymentGatewayClient client = new CashfreePaymentGatewayClient(sandboxProperties(baseUrl));

        assertThatThrownBy(() -> client.fetchOrder("missing"))
                .isInstanceOf(PaymentProcessingException.class)
                .satisfies(ex -> {
                    PaymentProcessingException pex = (PaymentProcessingException) ex;
                    assertThat(pex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(pex.getUpstreamStatusCode()).isEqualTo(404);
                    assertThat(pex.getGatewayErrorCode()).isEqualTo("order_not_found");
                });

        assertThatThrownBy(() -> client.fetchOrder("unauth"))
                .isInstanceOf(PaymentProcessingException.class)
                .satisfies(ex -> {
                    PaymentProcessingException pex = (PaymentProcessingException) ex;
                    assertThat(pex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(pex.getUpstreamStatusCode()).isEqualTo(401);
                    assertThat(pex.getGatewayErrorCode()).isEqualTo("authentication_error");
                });

        OffsetDateTime frozenExpiry = OffsetDateTime.of(2026, 12, 12, 10, 0, 0, 0, ZoneOffset.UTC);
        GatewayCreateOrderRequest createReq = new GatewayCreateOrderRequest(
                "cf_ord_idem_1",
                new BigDecimal("250.00"),
                "INR",
                "cust_1",
                "Priya Nair",
                "priya@fresh.in",
                "9876543210",
                "http://localhost:8081/return",
                null,
                "upi",
                frozenExpiry,
                "Fresh.in Order");

        client.createOrder(createReq);
        client.createOrder(createReq);
        assertThat(capturedKeys).hasSize(2);
        assertThat(capturedKeys.get(0)).isEqualTo(capturedKeys.get(1));
        assertThat(capturedBodies.get(0)).isEqualTo(capturedBodies.get(1));

        assertThatThrownBy(() -> client.createOrder(createReq))
                .isInstanceOf(PaymentProcessingException.class)
                .satisfies(ex -> {
                    PaymentProcessingException pex = (PaymentProcessingException) ex;
                    assertThat(pex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(pex.getUpstreamStatusCode()).isEqualTo(409);
                    assertThat(pex.getGatewayErrorCode()).isEqualTo("order_already_exists");
                });
    }

    @Test
    void malformedOrderAmountInFetchOrderYieldsNullInsteadOfParsingSilently() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pg/orders", exchange -> {
            String responseJson = """
                    {
                      "cf_order_id": "2149460599",
                      "order_id": "cf_ord_malformed_amt",
                      "order_status": "PAID",
                      "order_amount": "not-a-number",
                      "order_currency": "INR",
                      "payment_session_id": "session_malformed"
                    }
                    """;
            byte[] bytes = responseJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/pg";
        CashfreePaymentGatewayClient client = new CashfreePaymentGatewayClient(sandboxProperties(baseUrl));

        GatewayOrderStatus status = client.fetchOrder("cf_ord_malformed_amt");
        assertThat(status.gatewayOrderId()).isEqualTo("cf_ord_malformed_amt");
        assertThat(status.orderStatus()).isEqualTo("PAID");
        assertThat(status.orderAmount()).isNull();
    }

    @Test
    void cashfreeTimestampsParseToSameUtcInstantRegardlessOfJvmTimezone() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pg/orders", exchange -> {
            String responseJson = """
                    {
                      "cf_order_id": "2149460999",
                      "order_id": "cf_ord_tz_check",
                      "order_status": "ACTIVE",
                      "order_amount": 350.00,
                      "order_currency": "INR",
                      "payment_session_id": "session_tz_check",
                      "order_expiry_time": "2026-12-31T18:02:46+05:30"
                    }
                    """;
            byte[] bytes = responseJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        PaymentGatewayProperties props = sandboxProperties("http://127.0.0.1:" + server.getAddress().getPort() + "/pg");
        CashfreePaymentGatewayClient client = new CashfreePaymentGatewayClient(props);
        String webhookPayload = """
                {"data":{"order":{"order_id":"cf_ord_tz_check","order_amount":350.00,"order_currency":"INR"},"payment":{"cf_payment_id":"cf_pay_tz_1","payment_status":"SUCCESS","payment_amount":350.00,"payment_currency":"INR","payment_time":"2026-12-10T12:20:00+05:30","payment_completion_time":"2026-12-10T06:51:15Z"}},"type":"PAYMENT_SUCCESS_WEBHOOK","event_time":"2026-12-10T12:20:00+05:30"}
                """.trim();

        LocalDateTime expectedExpiryUtc = LocalDateTime.of(2026, 12, 31, 12, 32, 46);
        LocalDateTime expectedEventUtc = LocalDateTime.of(2026, 12, 10, 6, 50, 0);
        LocalDateTime expectedCompletionUtc = LocalDateTime.of(2026, 12, 10, 6, 51, 15);

        TimeZone originalTz = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));
            GatewayOrderStatus istOrder = client.fetchOrder("cf_ord_tz_check");
            GatewayWebhookNotification istWebhook = client.parseWebhook(webhookPayload, Map.of());

            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            GatewayOrderStatus nyOrder = client.fetchOrder("cf_ord_tz_check");
            GatewayWebhookNotification nyWebhook = client.parseWebhook(webhookPayload, Map.of());

            assertThat(istOrder.sessionExpiresAt()).isEqualTo(expectedExpiryUtc);
            assertThat(nyOrder.sessionExpiresAt()).isEqualTo(expectedExpiryUtc);
            assertThat(istWebhook.eventTime()).isEqualTo(expectedEventUtc);
            assertThat(nyWebhook.eventTime()).isEqualTo(expectedEventUtc);
            assertThat(istWebhook.attemptData().paymentTime()).isEqualTo(expectedEventUtc);
            assertThat(nyWebhook.attemptData().paymentTime()).isEqualTo(expectedEventUtc);
            assertThat(istWebhook.attemptData().completionTime()).isEqualTo(expectedCompletionUtc);
            assertThat(nyWebhook.attemptData().completionTime()).isEqualTo(expectedCompletionUtc);
        } finally {
            TimeZone.setDefault(originalTz);
        }
    }
}
