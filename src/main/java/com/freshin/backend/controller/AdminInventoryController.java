package com.freshin.backend.controller;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.requestDTO.InventoryAdjustmentRequestDTO;
import com.freshin.backend.dto.responseDTO.InventoryMovementResponseDTO;
import com.freshin.backend.dto.responseDTO.VendorListingResponseDTO;
import com.freshin.backend.service.InventoryService;

@RestController
@RequestMapping("/api/admin/inventory")
@PreAuthorize("hasRole('ADMIN')")
public class AdminInventoryController {

    private final InventoryService inventoryService;

    public AdminInventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping("/low-stock")
    public ResponseEntity<List<VendorListingResponseDTO>> getLowOrOutOfStockListings() {
        return ResponseEntity.ok(inventoryService.getLowOrOutOfStockListings());
    }

    @GetMapping("/movements")
    public ResponseEntity<List<InventoryMovementResponseDTO>> getInventoryMovements(
            @RequestParam(required = false) Long vendorListingId) {
        return ResponseEntity.ok(inventoryService.getMovements(vendorListingId));
    }

    @PatchMapping("/{listingId}/adjust")
    public ResponseEntity<InventoryMovementResponseDTO> adjustListingStock(
            @PathVariable Long listingId,
            @Valid @RequestBody InventoryAdjustmentRequestDTO request) {
        return ResponseEntity.ok(inventoryService.adjustStock(listingId, request));
    }

    @PostMapping("/adjust")
    public ResponseEntity<InventoryMovementResponseDTO> adjustStock(
            @Valid @RequestBody InventoryAdjustmentRequestDTO request) {
        return ResponseEntity.ok(inventoryService.adjustStock(null, request));
    }
}
