
package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class CouponResponseDTO {

    private Long id;

    private String code;

    private String discountType;

    private BigDecimal discountValue;

    private BigDecimal minimumOrderValue;

    private BigDecimal maximumDiscount;

    private Integer usageLimit;

    private Integer usedCount;

    private String description;

    private Boolean requiresOrganic;

    private Boolean active;

    private LocalDateTime startDate;

    private LocalDateTime expiryDate;
}
