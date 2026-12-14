
package com.freshin.backend.dto.requestDTO;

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
public class OrderRequestDTO {

    @NotNull(message = "Delivery address is required")
    @Positive
    private Long addressId;

    @Size(max = 50)
    private String couponCode;

    @NotBlank(message = "Payment method is required")
    @Pattern(
        regexp = "(?i)^(UPI|CARD|COD|Cash on Delivery)$",
        message = "Payment method must be UPI, Card, or Cash on Delivery"
    )
    private String paymentMethod;
}
