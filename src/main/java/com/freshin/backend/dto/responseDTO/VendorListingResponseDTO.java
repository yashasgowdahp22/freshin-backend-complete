package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class VendorListingResponseDTO {

    private Long id;

    private Long productId;

    private String productName;

    private Long supplierId;

    private String supplierName;

    private Long marketId;

    private String marketCode;

    private String marketLabel;

    private String marketHubName;

    private BigDecimal price;

    private BigDecimal originalPrice;

    private String unit;

    private String discountLabel;

    private String seasonalNote;

    private Integer stockQuantity;

    private Integer lowStockThreshold;

    private Boolean available;

    private String availabilityStatus;

    private LocalDateTime updatedAt;
}
