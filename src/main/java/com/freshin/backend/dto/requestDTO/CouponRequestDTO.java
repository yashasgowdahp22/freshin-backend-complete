
package com.freshin.backend.dto.requestDTO;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class CouponRequestDTO {

    @NotBlank(message = "Coupon code is required")
    @Pattern(regexp = "^[A-Za-z0-9]{3,16}$", message = "Coupon code must be 3-16 alphanumeric characters")
    private String code;

    @NotBlank(message = "Discount type is required")
    @Pattern(regexp = "(?i)^(FIXED|PERCENT|DELIVERY)$", message = "Discount type must be FIXED, PERCENT, or DELIVERY")
    private String discountType;

    @NotNull
    @DecimalMin(value = "0.01", message = "Discount value must be greater than 0")
    @DecimalMax(value = "100000.00", message = "Discount value exceeds maximum limit")
    private BigDecimal discountValue;

    @NotNull
    @DecimalMin("0.00")
    @DecimalMax("1000000.00")
    private BigDecimal minimumOrderValue = BigDecimal.ZERO;

    @DecimalMin("0.00")
    @DecimalMax("100000.00")
    private BigDecimal maximumDiscount;

    @NotNull
    @Positive(message = "Usage limit must be at least 1")
    @Max(value = 1000000, message = "Usage limit exceeds maximum allowed")
    private Integer usageLimit;

    private LocalDateTime startDate;

    @NotNull(message = "Expiry date is required")
    private LocalDateTime expiryDate;

    @Size(max = 500)
    private String description;

    private Boolean requiresOrganic = false;

    private Boolean active = true;
}
