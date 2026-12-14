package com.freshin.backend.controller;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.requestDTO.PaymentRequestDTO;
import com.freshin.backend.dto.requestDTO.PaymentVerificationRequestDTO;
import com.freshin.backend.dto.responseDTO.PaymentResponseDTO;
import com.freshin.backend.service.PaymentService;

@RestController
@RequestMapping("/api/payments")
@PreAuthorize("hasRole('CUSTOMER')")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/initiate")
    public ResponseEntity<PaymentResponseDTO> initiatePayment(@Valid @RequestBody PaymentRequestDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(paymentService.initiatePayment(request));
    }

    @PostMapping("/verify")
    public ResponseEntity<PaymentResponseDTO> verifyPayment(
            @Valid @RequestBody PaymentVerificationRequestDTO request) {
        return ResponseEntity.ok(paymentService.verifyPayment(request));
    }

    @PostMapping("/{paymentId}/verify")
    public ResponseEntity<PaymentResponseDTO> verifyPaymentById(@PathVariable Long paymentId) {
        return ResponseEntity.ok(paymentService.verifyPaymentById(paymentId));
    }

    @GetMapping("/order/{orderId}")
    public ResponseEntity<List<PaymentResponseDTO>> getPaymentsForOrder(@PathVariable Long orderId) {
        return ResponseEntity.ok(paymentService.getPaymentsForOrder(orderId));
    }

    @GetMapping("/{paymentId}")
    public ResponseEntity<PaymentResponseDTO> getPaymentById(@PathVariable Long paymentId) {
        return ResponseEntity.ok(paymentService.getPaymentById(paymentId));
    }

    @GetMapping("/{paymentId}/status")
    public ResponseEntity<PaymentResponseDTO> getPaymentStatus(
            @PathVariable Long paymentId,
            @RequestParam(defaultValue = "false") boolean sync) {
        return ResponseEntity.ok(paymentService.getPaymentStatus(paymentId, sync));
    }
}
