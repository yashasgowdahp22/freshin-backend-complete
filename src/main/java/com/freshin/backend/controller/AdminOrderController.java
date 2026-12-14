package com.freshin.backend.controller;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.requestDTO.OrderStatusUpdateRequestDTO;
import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.service.OrderService;

@RestController
@RequestMapping("/api/admin/orders")
@PreAuthorize("hasRole('ADMIN')")
public class AdminOrderController {

    private final OrderService orderService;

    public AdminOrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    public ResponseEntity<List<OrderResponseDTO>> getAdminOrders(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long marketId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String q) {
        String query = (search != null && !search.isBlank()) ? search : q;
        return ResponseEntity.ok(orderService.getAdminOrders(status, marketId, query));
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrderResponseDTO> getAdminOrderById(@PathVariable Long id) {
        return ResponseEntity.ok(orderService.getAdminOrderById(id));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<OrderResponseDTO> updateOrderStatus(
            @PathVariable Long id,
            @Valid @RequestBody OrderStatusUpdateRequestDTO request) {
        return ResponseEntity.ok(orderService.updateOrderStatus(id, request));
    }
}
