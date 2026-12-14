package com.freshin.backend.controller;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.requestDTO.VendorListingRequestDTO;
import com.freshin.backend.dto.responseDTO.VendorListingResponseDTO;
import com.freshin.backend.service.VendorListingService;

@RestController
@RequestMapping("/api/admin/listings")
@PreAuthorize("hasRole('ADMIN')")
public class AdminListingController {

    private final VendorListingService vendorListingService;

    public AdminListingController(VendorListingService vendorListingService) {
        this.vendorListingService = vendorListingService;
    }

    @GetMapping("/{id}")
    public ResponseEntity<VendorListingResponseDTO> getListingById(@PathVariable Long id) {
        return ResponseEntity.ok(vendorListingService.getListingById(id));
    }

    @GetMapping("/product/{productId}")
    public ResponseEntity<List<VendorListingResponseDTO>> getListingsByProduct(@PathVariable Long productId) {
        return ResponseEntity.ok(vendorListingService.getListingsByProduct(productId));
    }

    @GetMapping("/market/{marketId}")
    public ResponseEntity<List<VendorListingResponseDTO>> getListingsByMarket(
            @PathVariable Long marketId,
            @RequestParam(defaultValue = "false") boolean availableOnly) {
        return ResponseEntity.ok(vendorListingService.getListingsByMarket(marketId, availableOnly));
    }

    @PostMapping
    public ResponseEntity<VendorListingResponseDTO> createListing(
            @Valid @RequestBody VendorListingRequestDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(vendorListingService.createListing(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<VendorListingResponseDTO> updateListing(
            @PathVariable Long id,
            @Valid @RequestBody VendorListingRequestDTO request) {
        return ResponseEntity.ok(vendorListingService.updateListing(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteListing(@PathVariable Long id) {
        vendorListingService.deleteListing(id);
        return ResponseEntity.noContent().build();
    }
}
