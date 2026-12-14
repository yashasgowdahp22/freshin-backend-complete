
package com.freshin.backend.dto.requestDTO;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class CartItemRequestDTO {

    @Positive
    private Long vendorListingId;

    @Positive
    private Long listingId;

    @Positive
    private Long productId;

    @Positive
    private Long marketId;

    @NotNull(message = "Quantity is required")
    @Positive(message = "Quantity must be greater than 0")
    @Max(value = 1000, message = "Quantity cannot exceed 1000 units per line item")
    private Integer quantity;

    public Long resolveListingId() {
        return vendorListingId != null ? vendorListingId : listingId;
    }

    @AssertTrue(message = "Either vendorListingId (or listingId) or productId must be provided")
    public boolean hasTargetReference() {
        return resolveListingId() != null || productId != null;
    }
}
