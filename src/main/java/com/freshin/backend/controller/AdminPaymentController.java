package com.freshin.backend.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.responseDTO.PaymentResponseDTO;
import com.freshin.backend.dto.responseDTO.PaymentWebhookEventResponseDTO;
import com.freshin.backend.service.PaymentService;
import com.freshin.backend.service.PaymentWebhookService;

/**
 * Admin payment audit and reconciliation inspection endpoints.
 */
@RestController
@RequestMapping("/api/admin/payments")
@PreAuthorize("hasRole('ADMIN')")
public class AdminPaymentController {

    private final PaymentService paymentService;
    private final PaymentWebhookService paymentWebhookService;

    public AdminPaymentController(
            PaymentService paymentService,
            PaymentWebhookService paymentWebhookService) {
        this.paymentService = paymentService;
        this.paymentWebhookService = paymentWebhookService;
    }

    @GetMapping
    public ResponseEntity<List<PaymentResponseDTO>> listPayments(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Boolean needsReconciliation,
            @RequestParam(required = false) Long orderId) {
        return ResponseEntity.ok(paymentService.getAdminPayments(status, needsReconciliation, orderId));
    }

    @GetMapping("/{paymentId}")
    public ResponseEntity<PaymentResponseDTO> getPaymentById(@PathVariable Long paymentId) {
        return ResponseEntity.ok(paymentService.getAdminPaymentById(paymentId));
    }

    @GetMapping("/order/{orderId}")
    public ResponseEntity<List<PaymentResponseDTO>> getPaymentsForOrder(@PathVariable Long orderId) {
        return ResponseEntity.ok(paymentService.getAdminPayments(null, null, orderId));
    }

    @GetMapping("/webhooks")
    public ResponseEntity<List<PaymentWebhookEventResponseDTO>> listWebhookEvents(
            @RequestParam(required = false) String gatewayOrderId) {
        return ResponseEntity.ok(paymentWebhookService.getWebhookEvents(gatewayOrderId));
    }
}
