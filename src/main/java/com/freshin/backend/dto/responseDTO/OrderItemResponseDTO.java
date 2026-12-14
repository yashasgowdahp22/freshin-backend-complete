
package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class OrderItemResponseDTO {

    private Long id;

    private Long vendorListingId;

    private Long productId;

    private String productName;

    private String supplierName;

    private String imageUrl;

    private String unit;

    private Integer quantity;

    private BigDecimal unitPrice;

    private BigDecimal subtotal;
}
