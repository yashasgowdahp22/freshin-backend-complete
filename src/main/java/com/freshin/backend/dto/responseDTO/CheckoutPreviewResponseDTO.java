package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;
import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class CheckoutPreviewResponseDTO {

    private Long marketId;

    private String marketCode;

    private String marketName;

    private List<CartItemResponseDTO> items;

    private Integer totalQuantity;

    private BigDecimal subtotal;

    private BigDecimal deliveryFee;

    private BigDecimal freeDeliveryThreshold;

    private BigDecimal discountAmount;

    private BigDecimal totalAmount;

    private String couponCode;

    private Boolean couponValid;

    private String couponMessage;
}
