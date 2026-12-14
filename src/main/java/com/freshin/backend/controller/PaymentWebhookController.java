package com.freshin.backend.controller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.service.PaymentWebhookService;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Public inbound webhook receiver authenticating payloads via cryptographic gateway signatures.
 */
@RestController
@RequestMapping("/api/payments/webhooks")
public class PaymentWebhookController {

    private final PaymentWebhookService paymentWebhookService;

    public PaymentWebhookController(PaymentWebhookService paymentWebhookService) {
        this.paymentWebhookService = paymentWebhookService;
    }

    @PostMapping("/cashfree")
    public ResponseEntity<Map<String, Object>> receiveCashfreeWebhook(HttpServletRequest request) throws IOException {
        byte[] rawBytes = StreamUtils.copyToByteArray(request.getInputStream());
        String rawBody = new String(rawBytes, StandardCharsets.UTF_8);

        Map<String, String> headers = new LinkedHashMap<>();
        for (String headerName : Collections.list(request.getHeaderNames())) {
            headers.put(headerName, request.getHeader(headerName));
        }

        return ResponseEntity.ok(paymentWebhookService.handleCashfreeWebhook(rawBody, headers));
    }
}
