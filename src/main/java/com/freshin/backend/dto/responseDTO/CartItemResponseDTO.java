
package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class CartItemResponseDTO {

    private Long id;

    private Long vendorListingId;

    private Long productId;

    private String productName;

    private Long supplierId;

    private String supplierName;

    private String imageUrl;

    private String unit;

    private BigDecimal unitPrice;

    private BigDecimal originalPrice;

    private Integer quantity;

    private BigDecimal subtotal;

    private Integer stockQuantity;

    private Boolean available;

    private Boolean organic;
}
