package com.freshin.backend.service;

import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.InventoryAdjustmentRequestDTO;
import com.freshin.backend.dto.responseDTO.InventoryMovementResponseDTO;
import com.freshin.backend.dto.responseDTO.VendorListingResponseDTO;
import com.freshin.backend.entity.InventoryMovement;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.VendorListing;
import com.freshin.backend.repository.InventoryMovementRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.VendorListingRepository;
import com.freshin.backend.security.SecurityUtils;

@Service
public class InventoryService {

    private static final Set<String> ALLOWED_MOVEMENT_TYPES = Set.of(
            "RESTOCK",
            "MANUAL_ADJUSTMENT",
            "ORDER_DEDUCTION",
            "ORDER_RESTORE",
            "DAMAGE",
            "EXPIRY",
            "RETURN"
    );

    private final InventoryMovementRepository inventoryMovementRepository;
    private final VendorListingRepository vendorListingRepository;
    private final UserRepository userRepository;
    private final SecurityUtils securityUtils;

    public InventoryService(
            InventoryMovementRepository inventoryMovementRepository,
            VendorListingRepository vendorListingRepository,
            UserRepository userRepository,
            SecurityUtils securityUtils) {
        this.inventoryMovementRepository = inventoryMovementRepository;
        this.vendorListingRepository = vendorListingRepository;
        this.userRepository = userRepository;
        this.securityUtils = securityUtils;
    }

    @Transactional(readOnly = true)
    public List<InventoryMovementResponseDTO> getMovements(Long vendorListingId) {
        if (vendorListingId != null) {
            if (!vendorListingRepository.existsById(vendorListingId)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Vendor listing not found");
            }
            return inventoryMovementRepository.findByVendorListingIdWithDetails(vendorListingId)
                    .stream()
                    .map(this::toMovementResponseDTO)
                    .toList();
        }
        return inventoryMovementRepository.findAllWithDetailsOrderByCreatedAtDesc()
                .stream()
                .map(this::toMovementResponseDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<VendorListingResponseDTO> getLowOrOutOfStockListings() {
        return vendorListingRepository.findLowOrOutOfStock()
                .stream()
                .map(InventoryService::toVendorListingResponseDTO)
                .toList();
    }

    @Transactional
    public InventoryMovementResponseDTO adjustStock(Long pathListingId, InventoryAdjustmentRequestDTO request) {
        Long listingId = pathListingId != null ? pathListingId : request.getVendorListingId();
        if (listingId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vendor listing ID is required");
        }

        VendorListing listing = vendorListingRepository.findByIdForUpdate(listingId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vendor listing not found"));

        int previousStock = listing.getStockQuantity() != null ? listing.getStockQuantity() : 0;
        int newStock;
        int quantityChanged;

        if (request.getNewStockQuantity() != null) {
            newStock = request.getNewStockQuantity();
            quantityChanged = newStock - previousStock;
        } else if (request.getQuantityChanged() != null) {
            quantityChanged = request.getQuantityChanged();
            newStock = previousStock + quantityChanged;
        } else {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Either quantityChanged or newStockQuantity must be provided");
        }

        if (newStock < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Resulting stock quantity cannot be negative (current: " + previousStock + ")");
        }

        String movementType = normalizeMovementType(request.getMovementType(), quantityChanged);
        listing.setStockQuantity(newStock);
        vendorListingRepository.save(listing);

        User changedBy = resolveAuthenticatedUserOrNull();
        InventoryMovement saved = recordMovement(
                listing,
                previousStock,
                quantityChanged,
                newStock,
                movementType,
                request.getReason().trim(),
                changedBy
        );
        return toMovementResponseDTO(saved);
    }

    @Transactional
    public InventoryMovement recordMovement(
            VendorListing listing,
            int previousStock,
            int quantityChanged,
            int newStock,
            String movementType,
            String reason,
            User changedBy) {
        InventoryMovement movement = new InventoryMovement();
        movement.setVendorListing(listing);
        movement.setPreviousStock(previousStock);
        movement.setQuantityChanged(quantityChanged);
        movement.setNewStock(newStock);
        movement.setMovementType(movementType);
        movement.setReason(reason);
        movement.setChangedBy(changedBy);
        return inventoryMovementRepository.save(movement);
    }

    public User resolveAuthenticatedUserOrNull() {
        try {
            Long userId = securityUtils.getCurrentUserId();
            return userRepository.findById(userId).orElse(null);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    public InventoryMovementResponseDTO toMovementResponseDTO(InventoryMovement movement) {
        InventoryMovementResponseDTO dto = new InventoryMovementResponseDTO();
        dto.setId(movement.getId());
        if (movement.getVendorListing() != null) {
            VendorListing listing = movement.getVendorListing();
            dto.setVendorListingId(listing.getId());
            if (listing.getProduct() != null) {
                dto.setProductId(listing.getProduct().getId());
                dto.setProductName(listing.getProduct().getName());
            }
            if (listing.getMarket() != null) {
                dto.setMarketName(listing.getMarket().getLabel());
            }
            if (listing.getSupplier() != null) {
                dto.setSupplierName(listing.getSupplier().getName());
            }
        }
        dto.setPreviousStock(movement.getPreviousStock());
        dto.setQuantityChanged(movement.getQuantityChanged());
        dto.setNewStock(movement.getNewStock());
        dto.setMovementType(movement.getMovementType());
        dto.setReason(movement.getReason());
        if (movement.getChangedBy() != null) {
            dto.setChangedByName(movement.getChangedBy().getFullName());
        }
        dto.setCreatedAt(movement.getCreatedAt());
        return dto;
    }

    public static VendorListingResponseDTO toVendorListingResponseDTO(VendorListing listing) {
        VendorListingResponseDTO dto = new VendorListingResponseDTO();
        dto.setId(listing.getId());
        if (listing.getProduct() != null) {
            dto.setProductId(listing.getProduct().getId());
            dto.setProductName(listing.getProduct().getName());
        }
        if (listing.getSupplier() != null) {
            dto.setSupplierId(listing.getSupplier().getId());
            dto.setSupplierName(listing.getSupplier().getName());
        }
        if (listing.getMarket() != null) {
            dto.setMarketId(listing.getMarket().getId());
            dto.setMarketCode(listing.getMarket().getCode());
            dto.setMarketLabel(listing.getMarket().getLabel());
            dto.setMarketHubName(listing.getMarket().getHubName());
        }
        dto.setPrice(listing.getPrice());
        dto.setOriginalPrice(listing.getOriginalPrice());
        dto.setUnit(listing.getUnit());
        dto.setDiscountLabel(listing.getDiscountLabel());
        dto.setSeasonalNote(listing.getSeasonalNote());
        dto.setStockQuantity(listing.getStockQuantity());
        dto.setLowStockThreshold(listing.getLowStockThreshold());
        dto.setAvailable(listing.getAvailable());
        dto.setAvailabilityStatus(computeAvailabilityStatus(listing));
        dto.setUpdatedAt(listing.getUpdatedAt());
        return dto;
    }

    public static String computeAvailabilityStatus(VendorListing listing) {
        if (!Boolean.TRUE.equals(listing.getAvailable())) {
            return "UNAVAILABLE";
        }
        int stock = listing.getStockQuantity() != null ? listing.getStockQuantity() : 0;
        if (stock <= 0) {
            return "OUT_OF_STOCK";
        }
        int threshold = listing.getLowStockThreshold() != null ? listing.getLowStockThreshold() : 10;
        if (stock <= threshold) {
            return "LOW_STOCK";
        }
        return "IN_STOCK";
    }

    private String normalizeMovementType(String rawType, int quantityChanged) {
        if (rawType == null || rawType.isBlank()) {
            return quantityChanged > 0 ? "RESTOCK" : "MANUAL_ADJUSTMENT";
        }
        String normalized = rawType.trim().toUpperCase();
        if (!ALLOWED_MOVEMENT_TYPES.contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported movement type: " + rawType);
        }
        return normalized;
    }
}
