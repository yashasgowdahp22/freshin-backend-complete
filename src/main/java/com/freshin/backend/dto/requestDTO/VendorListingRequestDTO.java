
package com.freshin.backend.dto.requestDTO;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class VendorListingRequestDTO {

    @NotNull
    @Positive
    private Long productId;

    @NotNull
    @Positive
    private Long supplierId;

    @NotNull
    @Positive
    private Long marketId;

    @NotNull
    @DecimalMin("0.01")
    @DecimalMax("1000000.00")
    private BigDecimal price;

    @DecimalMin("0.01")
    @DecimalMax("1000000.00")
    private BigDecimal originalPrice;

    @NotBlank
    @Size(max = 30)
    private String unit;

    @Size(max = 50)
    private String discountLabel;

    @Size(max = 100)
    private String seasonalNote;

    @NotNull
    @PositiveOrZero
    @Max(1000000)
    private Integer stockQuantity = 0;

    private Boolean available = true;

    @NotNull
    @PositiveOrZero
    @Max(100000)
    private Integer lowStockThreshold = 10;
}
