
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
public class PaymentRequestDTO {

    @NotNull(message = "Order ID is required")
    @Positive
    private Long orderId;

    @NotBlank(message = "Payment method is required")
    @Pattern(
        regexp = "(?i)^(UPI|CARD|COD|Cash on Delivery)$",
        message = "Payment method must be UPI, Card, or Cash on Delivery"
    )
    private String paymentMethod;

    @Size(max = 30)
    private String upiApp;

    @Pattern(
        regexp = "^$|^[a-zA-Z0-9.\\-_]{2,}@[a-zA-Z]{2,}$",
        message = "Enter a valid UPI ID (e.g. name@oksbi)"
    )
    @Size(max = 150)
    private String upiId;

    @Size(max = 500)
    private String returnUrl;
}
