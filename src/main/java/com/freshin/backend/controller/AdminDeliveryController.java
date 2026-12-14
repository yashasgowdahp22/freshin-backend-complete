package com.freshin.backend.controller;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.requestDTO.DeliveryAssignmentRequestDTO;
import com.freshin.backend.dto.requestDTO.DeliveryPartnerRequestDTO;
import com.freshin.backend.dto.responseDTO.DeliveryPartnerResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderDeliveryResponseDTO;
import com.freshin.backend.service.DeliveryPartnerService;
import com.freshin.backend.service.OrderDeliveryService;

@RestController
@RequestMapping("/api/admin/delivery")
@PreAuthorize("hasRole('ADMIN')")
public class AdminDeliveryController {

    private final DeliveryPartnerService deliveryPartnerService;
    private final OrderDeliveryService orderDeliveryService;

    public AdminDeliveryController(
            DeliveryPartnerService deliveryPartnerService,
            OrderDeliveryService orderDeliveryService) {
        this.deliveryPartnerService = deliveryPartnerService;
        this.orderDeliveryService = orderDeliveryService;
    }

    @GetMapping("/partners")
    public ResponseEntity<List<DeliveryPartnerResponseDTO>> getDeliveryPartners(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(deliveryPartnerService.getPartners(status));
    }

    @GetMapping("/partners/{id}")
    public ResponseEntity<DeliveryPartnerResponseDTO> getDeliveryPartnerById(@PathVariable Long id) {
        return ResponseEntity.ok(deliveryPartnerService.getPartnerById(id));
    }

    @PostMapping("/partners")
    public ResponseEntity<DeliveryPartnerResponseDTO> createDeliveryPartner(
            @Valid @RequestBody DeliveryPartnerRequestDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(deliveryPartnerService.createPartner(request));
    }

    @PutMapping("/partners/{id}")
    public ResponseEntity<DeliveryPartnerResponseDTO> updateDeliveryPartner(
            @PathVariable Long id,
            @Valid @RequestBody DeliveryPartnerRequestDTO request) {
        return ResponseEntity.ok(deliveryPartnerService.updatePartner(id, request));
    }

    @DeleteMapping("/partners/{id}")
    public ResponseEntity<Void> deleteDeliveryPartner(@PathVariable Long id) {
        deliveryPartnerService.deletePartner(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/orders")
    public ResponseEntity<List<OrderDeliveryResponseDTO>> getAllDeliveries() {
        return ResponseEntity.ok(orderDeliveryService.getAllDeliveries());
    }

    @GetMapping("/orders/{orderId}")
    public ResponseEntity<OrderDeliveryResponseDTO> getDeliveryByOrder(@PathVariable Long orderId) {
        return ResponseEntity.ok(orderDeliveryService.getDeliveryByOrderId(orderId));
    }

    @PatchMapping("/orders/{orderId}")
    public ResponseEntity<OrderDeliveryResponseDTO> assignOrUpdateDelivery(
            @PathVariable Long orderId,
            @Valid @RequestBody DeliveryAssignmentRequestDTO request) {
        return ResponseEntity.ok(orderDeliveryService.assignOrUpdateDelivery(orderId, request));
    }
}
