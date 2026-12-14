package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class CouponValidationResponseDTO {

    private boolean valid;

    private String code;

    private String discountType;

    private BigDecimal discountValue;

    private BigDecimal discountAmount;

    private BigDecimal finalPayable;

    private String message;
}
