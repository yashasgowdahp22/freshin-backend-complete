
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
public class ProductRequestDTO {

    @NotBlank(message = "Product name is required")
    @Size(min = 2, max = 150)
    private String name;

    @Size(max = 100)
    private String variety;

    @Size(max = 120)
    private String originRegion;

    @Size(max = 1000)
    private String description;

    @Size(max = 120)
    private String assetKey;

    @Size(max = 500)
    private String imageUrl;

    @Size(max = 20)
    private String rating;

    @Size(max = 30)
    private String reviews;

    @Size(max = 500)
    private String tags;

    @NotNull(message = "Category is required")
    @Positive
    private Long categoryId;

    @Positive
    private Long subcategoryId;

    private Boolean featured = false;

    private Boolean deal = false;

    private Boolean organic = false;

    private Boolean seasonal = false;

    private Boolean bestSeller = false;

    private Boolean imported = false;

    private Boolean active = true;

    // Optional initial vendor listing fields when creating a product from Admin Portal
    @DecimalMin(value = "0.01", message = "Price must be greater than 0")
    @DecimalMax(value = "1000000.00", message = "Price exceeds maximum limit")
    private BigDecimal price;

    @DecimalMin(value = "0.01", message = "Original price must be greater than 0")
    @DecimalMax(value = "1000000.00", message = "Original price exceeds maximum limit")
    private BigDecimal originalPrice;

    @Size(max = 30)
    private String unit;

    @PositiveOrZero
    @Max(1000000)
    private Integer stockQuantity;

    @PositiveOrZero
    @Max(100000)
    private Integer lowStockThreshold;

    @Positive
    private Long supplierId;

    @Positive
    private Long marketId;

    private Boolean applyToAllMarkets = false;
}
