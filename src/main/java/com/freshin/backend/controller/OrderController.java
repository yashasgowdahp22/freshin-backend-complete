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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.requestDTO.CouponValidationRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderCancelRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderRequestDTO;
import com.freshin.backend.dto.responseDTO.CheckoutPreviewResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderDeliveryResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.service.OrderDeliveryService;
import com.freshin.backend.service.OrderService;

@RestController
@RequestMapping("/api/orders")
@PreAuthorize("hasRole('CUSTOMER')")
public class OrderController {

    private final OrderService orderService;
    private final OrderDeliveryService orderDeliveryService;

    public OrderController(OrderService orderService, OrderDeliveryService orderDeliveryService) {
        this.orderService = orderService;
        this.orderDeliveryService = orderDeliveryService;
    }

    @PostMapping("/preview")
    public ResponseEntity<CheckoutPreviewResponseDTO> previewCheckout(
            @RequestParam(required = false) String couponCode,
            @RequestBody(required = false) CouponValidationRequestDTO body) {
        String code = (couponCode != null && !couponCode.isBlank())
                ? couponCode
                : (body != null ? body.getCode() : null);
        return ResponseEntity.ok(orderService.previewCheckout(code));
    }

    @PostMapping
    public ResponseEntity<OrderResponseDTO> placeOrder(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody OrderRequestDTO request) {
        OrderService.CheckoutPlacementResult result =
                orderService.placeOrderWithIdempotency(request, idempotencyKey);
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(result.order());
    }

    @GetMapping
    public ResponseEntity<List<OrderResponseDTO>> getMyOrders() {
        return ResponseEntity.ok(orderService.getMyOrders());
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrderResponseDTO> getMyOrderById(@PathVariable Long id) {
        return ResponseEntity.ok(orderService.getMyOrderById(id));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<OrderResponseDTO> cancelMyOrder(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) OrderCancelRequestDTO request) {
        return ResponseEntity.ok(orderService.cancelMyOrder(id, request));
    }

    @GetMapping("/{id}/delivery")
    public ResponseEntity<OrderDeliveryResponseDTO> getOrderDelivery(@PathVariable Long id) {
        return ResponseEntity.ok(orderDeliveryService.getDeliveryByOrderId(id));
    }
}
