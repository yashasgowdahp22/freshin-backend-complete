
package com.freshin.backend.dto.requestDTO;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class CustomerStatusUpdateRequestDTO {

    @NotBlank(message = "Customer status is required")
    @Pattern(regexp = "(?i)^(ACTIVE|INACTIVE|BLOCKED)$", message = "Status must be ACTIVE, INACTIVE, or BLOCKED")
    private String status;
}
