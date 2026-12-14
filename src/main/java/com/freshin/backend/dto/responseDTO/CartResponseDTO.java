
package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;
import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class CartResponseDTO {

    private Long id;

    private Long marketId;

    private String marketCode;

    private String marketName;

    private List<CartItemResponseDTO> items;

    private Integer totalItems;

    private BigDecimal subtotal;

    private BigDecimal totalSavings;

    private BigDecimal totalAmount;
}
