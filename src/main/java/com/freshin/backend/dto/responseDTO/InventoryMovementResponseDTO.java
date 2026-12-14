package com.freshin.backend.dto.responseDTO;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class InventoryMovementResponseDTO {

    private Long id;

    private Long vendorListingId;

    private Long productId;

    private String productName;

    private String marketName;

    private String supplierName;

    private Integer previousStock;

    private Integer quantityChanged;

    private Integer newStock;

    private String movementType;

    private String reason;

    private String changedByName;

    private LocalDateTime createdAt;
}
