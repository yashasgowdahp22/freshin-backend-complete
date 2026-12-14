
package com.freshin.backend.dto.requestDTO;

import java.time.LocalDateTime;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class DeliveryAssignmentRequestDTO {

    @Positive
    private Long deliveryPartnerId;

    @Positive
    private Long orderId;

    @Pattern(
        regexp = "(?i)^(UNASSIGNED|ASSIGNED|SORTING_AT_HUB|READY_FOR_PICKUP|IN_TRANSIT|DELIVERED|CANCELLED)$",
        message = "Unsupported delivery status"
    )
    private String status;

    private LocalDateTime estimatedDeliveryTime;

    @Size(max = 500)
    private String deliveryNotes;
}
