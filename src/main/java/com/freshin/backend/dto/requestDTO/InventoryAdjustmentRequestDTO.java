
package com.freshin.backend.dto.requestDTO;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class InventoryAdjustmentRequestDTO {

    @Positive
    private Long vendorListingId;

    @Min(value = -100000, message = "Quantity change is out of range")
    @Max(value = 100000, message = "Quantity change is out of range")
    private Integer quantityChanged;

    @PositiveOrZero(message = "New stock quantity cannot be negative")
    @Max(value = 1000000, message = "Stock quantity exceeds maximum limit")
    private Integer newStockQuantity;

    @Pattern(
        regexp = "^$|(?i)^(RESTOCK|MANUAL_ADJUSTMENT|ORDER_DEDUCTION|ORDER_RESTORE|DAMAGE|EXPIRY|RETURN)$",
        message = "Unsupported inventory movement type"
    )
    @Size(max = 30)
    private String movementType;

    @NotBlank(message = "Movement reason is required")
    @Size(min = 3, max = 500)
    private String reason;

    @AssertTrue(message = "Either quantityChanged or newStockQuantity must be provided")
    public boolean hasStockChange() {
        return quantityChanged != null || newStockQuantity != null;
    }
}
