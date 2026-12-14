
package com.freshin.backend.dto.requestDTO;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class OrderStatusUpdateRequestDTO {

    @NotBlank(message = "Order status is required")
    @Pattern(
        regexp = "(?i)^(PENDING|CONFIRMED|PROCESSING|PACKED|OUT_FOR_DELIVERY|DELIVERED|CANCELLED)$",
        message = "Unsupported order status"
    )
    private String status;

    @Size(max = 500)
    private String description;
}
