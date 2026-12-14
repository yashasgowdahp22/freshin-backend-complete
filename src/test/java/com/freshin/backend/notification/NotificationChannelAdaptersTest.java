package com.freshin.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.freshin.backend.config.NotificationProperties;
import com.freshin.backend.entity.NotificationDeliveryStatus;
import com.freshin.backend.entity.NotificationType;
import com.sun.net.httpserver.HttpServer;

class NotificationChannelAdaptersTest {

    @Test
    void mobileNumberUtilsValidatesAndNormalizesWithoutExposingRawDigitsWhenMasked() {
        assertThat(MobileNumberUtils.normalizeToE164("9876543210", "+91")).isEqualTo("+919876543210");
        assertThat(MobileNumberUtils.normalizeToE164("+91 98765-43210", "+91")).isEqualTo("+919876543210");
        assertThat(MobileNumberUtils.normalizeToE164("1234567890", "+91")).isNull();
        assertThat(MobileNumberUtils.normalizeToE164("abc", "+91")).isNull();
        assertThat(MobileNumberUtils.normalizeToE164("", "+91")).isNull();
        assertThat(MobileNumberUtils.maskMobile("9876543210")).isEqualTo("******3210");
    }

    @Test
    void mockAdaptersAcceptValidTransactionalRequestsWithReferenceIds() {
        MockSmsProviderClient mockSms = new MockSmsProviderClient();
        ChannelDeliveryOutcome smsOutcome = mockSms.sendSms(new SmsProviderClient.SmsMessageRequest(
                10L, "ORDER_PLACED:order:1", NotificationType.ORDER_PLACED, "+919876543210", "Test order placed"));
        assertThat(smsOutcome.status()).isEqualTo(NotificationDeliveryStatus.ACCEPTED);
        assertThat(smsOutcome.providerName()).isEqualTo(MockSmsProviderClient.PROVIDER_NAME);
        assertThat(smsOutcome.providerReferenceId()).startsWith("mock_sms_");

        MockWhatsAppProviderClient mockWa = new MockWhatsAppProviderClient();
        ChannelDeliveryOutcome waOutcome = mockWa.sendTemplateMessage(new WhatsAppProviderClient.WhatsAppTemplateRequest(
                11L, "ORDER_PLACED:order:1", NotificationType.ORDER_PLACED, "+919876543210",
                "freshin_order_placed", "en", List.of("Asha", "ORD-1")));
        assertThat(waOutcome.status()).isEqualTo(NotificationDeliveryStatus.ACCEPTED);
        assertThat(waOutcome.providerName()).isEqualTo(MockWhatsAppProviderClient.PROVIDER_NAME);
        assertThat(waOutcome.providerReferenceId()).startsWith("mock_wa_");
    }

    @Test
    void httpSmsAdapterHandlesSuccessTransientFailureAndPermanentConfigurationFailure() throws Exception {
        NotificationProperties missingConfigProps = new NotificationProperties();
        missingConfigProps.getSms().setProvider("http");
        HttpSmsProviderClient unconfiguredClient = new HttpSmsProviderClient(missingConfigProps);
        ChannelDeliveryOutcome missingOutcome = unconfiguredClient.sendSms(
                new SmsProviderClient.SmsMessageRequest(
                        1L, "ORDER_PLACED:order:1", NotificationType.ORDER_PLACED, "+919876543210", "Order placed"));
        assertThat(missingOutcome.status()).isEqualTo(NotificationDeliveryStatus.PERMANENTLY_FAILED);
        assertThat(missingOutcome.retryable()).isFalse();

        AtomicReference<String> capturedAuth = new AtomicReference<>();
        AtomicReference<String> capturedApiKey = new AtomicReference<>();
        AtomicReference<String> capturedBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/sms", exchange -> {
                capturedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                capturedApiKey.set(exchange.getRequestHeaders().getFirst("X-API-Key"));
                capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] resp = "{\"messageId\":\"sms_ref_101\"}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(202, resp.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(resp);
                }
            });
            server.createContext("/sms-retry", exchange -> {
                byte[] resp = "rate limit".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(503, resp.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(resp);
                }
            });
            server.createContext("/sms-bad", exchange -> {
                byte[] resp = "invalid sender".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(400, resp.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(resp);
                }
            });
            server.start();

            int port = server.getAddress().getPort();
            NotificationProperties props = new NotificationProperties();
            props.getSms().setProvider("http");
            props.getSms().setApiUrl("http://127.0.0.1:" + port + "/sms");
            props.getSms().setApiKey("test-sms-api-key");
            props.getSms().setAuthToken("test-sms-bearer");
            props.getSms().setSenderId("FRSHIN");

            HttpSmsProviderClient client = new HttpSmsProviderClient(props);
            ChannelDeliveryOutcome ok = client.sendSms(new SmsProviderClient.SmsMessageRequest(
                    2L, "ORDER_PLACED:order:2", NotificationType.ORDER_PLACED, "+919876543210", "Placed"));
            assertThat(ok.status()).isEqualTo(NotificationDeliveryStatus.ACCEPTED);
            assertThat(ok.providerReferenceId()).isEqualTo("sms_ref_101");
            assertThat(capturedAuth.get()).isEqualTo("Bearer test-sms-bearer");
            assertThat(capturedApiKey.get()).isEqualTo("test-sms-api-key");
            assertThat(capturedBody.get()).contains("+919876543210").contains("FRSHIN");

            props.getSms().setApiUrl("http://127.0.0.1:" + port + "/sms-retry");
            ChannelDeliveryOutcome retryableFail = client.sendSms(new SmsProviderClient.SmsMessageRequest(
                    3L, "ORDER_PLACED:order:3", NotificationType.ORDER_PLACED, "+919876543210", "Placed"));
            assertThat(retryableFail.status()).isEqualTo(NotificationDeliveryStatus.FAILED);
            assertThat(retryableFail.retryable()).isTrue();
            assertThat(retryableFail.failureReason()).doesNotContain("test-sms-api-key").doesNotContain("test-sms-bearer");

            props.getSms().setApiUrl("http://127.0.0.1:" + port + "/sms-bad");
            ChannelDeliveryOutcome permanentFail = client.sendSms(new SmsProviderClient.SmsMessageRequest(
                    4L, "ORDER_PLACED:order:4", NotificationType.ORDER_PLACED, "+919876543210", "Placed"));
            assertThat(permanentFail.status()).isEqualTo(NotificationDeliveryStatus.PERMANENTLY_FAILED);
            assertThat(permanentFail.retryable()).isFalse();

            props.getSms().setApiUrl("file:///etc/passwd");
            ChannelDeliveryOutcome invalidScheme = client.sendSms(new SmsProviderClient.SmsMessageRequest(
                    4L, "ORDER_PLACED:order:4", NotificationType.ORDER_PLACED, "+919876543210", "Placed"));
            assertThat(invalidScheme.status()).isEqualTo(NotificationDeliveryStatus.PERMANENTLY_FAILED);
            assertThat(invalidScheme.retryable()).isFalse();
            assertThat(invalidScheme.failureReason()).contains("http or https");

            props.getSms().setApiUrl("https://user:secret@sms.example.com/send");
            ChannelDeliveryOutcome userInfoUrl = client.sendSms(new SmsProviderClient.SmsMessageRequest(
                    4L, "ORDER_PLACED:order:4", NotificationType.ORDER_PLACED, "+919876543210", "Placed"));
            assertThat(userInfoUrl.status()).isEqualTo(NotificationDeliveryStatus.PERMANENTLY_FAILED);
            assertThat(userInfoUrl.retryable()).isFalse();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void httpWhatsAppAdapterSendsApprovedTemplatePayloadAndDistinguishesRetries() throws IOException {
        AtomicReference<String> capturedAuth = new AtomicReference<>();
        AtomicReference<String> capturedBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/wa", exchange -> {
                capturedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] resp = "{\"messages\":[{\"id\":\"wamid.test123\"}]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, resp.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(resp);
                }
            });
            server.createContext("/wa-429", exchange -> {
                byte[] resp = "throttled".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(429, resp.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(resp);
                }
            });
            server.createContext("/wa-400", exchange -> {
                byte[] resp = "unapproved template".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(400, resp.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(resp);
                }
            });
            server.start();

            int port = server.getAddress().getPort();
            NotificationProperties props = new NotificationProperties();
            props.getWhatsapp().setProvider("meta");
            props.getWhatsapp().setApiUrl("http://127.0.0.1:" + port + "/wa");
            props.getWhatsapp().setAccessToken("test-wa-token");

            HttpWhatsAppProviderClient client = new HttpWhatsAppProviderClient(props);
            ChannelDeliveryOutcome ok = client.sendTemplateMessage(new WhatsAppProviderClient.WhatsAppTemplateRequest(
                    5L, "ORDER_DELIVERED:order:5", NotificationType.ORDER_DELIVERED, "+919876543210",
                    "freshin_order_delivered", "en", List.of("Asha", "ORD-5")));
            assertThat(ok.status()).isEqualTo(NotificationDeliveryStatus.ACCEPTED);
            assertThat(ok.providerReferenceId()).isEqualTo("wamid.test123");
            assertThat(capturedAuth.get()).isEqualTo("Bearer test-wa-token");
            assertThat(capturedBody.get())
                    .contains("\"messaging_product\":\"whatsapp\"")
                    .contains("\"type\":\"template\"")
                    .contains("\"name\":\"freshin_order_delivered\"")
                    .contains("\"to\":\"919876543210\"");

            props.getWhatsapp().setApiUrl("http://127.0.0.1:" + port + "/wa-429");
            ChannelDeliveryOutcome retryableFail = client.sendTemplateMessage(
                    new WhatsAppProviderClient.WhatsAppTemplateRequest(
                            6L, "ORDER_DELIVERED:order:6", NotificationType.ORDER_DELIVERED, "+919876543210",
                            "freshin_order_delivered", "en", List.of("Asha", "ORD-6")));
            assertThat(retryableFail.status()).isEqualTo(NotificationDeliveryStatus.FAILED);
            assertThat(retryableFail.retryable()).isTrue();

            props.getWhatsapp().setApiUrl("http://127.0.0.1:" + port + "/wa-400");
            ChannelDeliveryOutcome permFail = client.sendTemplateMessage(
                    new WhatsAppProviderClient.WhatsAppTemplateRequest(
                            7L, "ORDER_DELIVERED:order:7", NotificationType.ORDER_DELIVERED, "+919876543210",
                            "freshin_order_delivered", "en", List.of("Asha", "ORD-7")));
            assertThat(permFail.status()).isEqualTo(NotificationDeliveryStatus.PERMANENTLY_FAILED);
            assertThat(permFail.retryable()).isFalse();

            props.getWhatsapp().setApiUrl("ftp://invalid.example.com/wa");
            ChannelDeliveryOutcome badScheme = client.sendTemplateMessage(
                    new WhatsAppProviderClient.WhatsAppTemplateRequest(
                            7L, "ORDER_DELIVERED:order:7", NotificationType.ORDER_DELIVERED, "+919876543210",
                            "freshin_order_delivered", "en", List.of("Asha", "ORD-7")));
            assertThat(badScheme.status()).isEqualTo(NotificationDeliveryStatus.PERMANENTLY_FAILED);
            assertThat(badScheme.retryable()).isFalse();

            server.createContext("/v20.0/99887766/messages", exchange -> {
                byte[] resp = "{\"messages\":[{\"id\":\"wamid.phoneid1\"}]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, resp.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(resp);
                }
            });
            props.getWhatsapp().setApiUrl("");
            props.getWhatsapp().setBaseUrl("http://127.0.0.1:" + port);
            props.getWhatsapp().setApiVersion("v20.0");
            props.getWhatsapp().setPhoneNumberId("99887766");
            ChannelDeliveryOutcome phoneIdOutcome = client.sendTemplateMessage(
                    new WhatsAppProviderClient.WhatsAppTemplateRequest(
                            8L, "ORDER_DELIVERED:order:8", NotificationType.ORDER_DELIVERED, "+919876543210",
                            "freshin_order_delivered", "en", List.of("Asha", "ORD-8")));
            assertThat(phoneIdOutcome.status()).isEqualTo(NotificationDeliveryStatus.ACCEPTED);
            assertThat(phoneIdOutcome.providerReferenceId()).isEqualTo("wamid.phoneid1");
        } finally {
            server.stop(0);
        }
    }
}
