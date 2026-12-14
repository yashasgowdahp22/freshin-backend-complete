
package com.freshin.backend.dto.requestDTO;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class DeliveryPartnerRequestDTO {

    @NotBlank(message = "Partner name is required")
    @Size(min = 2, max = 100)
    private String name;

    @NotBlank(message = "Phone number is required")
    @Pattern(regexp = "^[6-9]\\d{9}$", message = "Phone must be a valid 10-digit Indian mobile number")
    private String phone;

    @Email(message = "Enter a valid email address")
    @Size(max = 150)
    private String email;

    @Size(max = 50)
    private String vehicleType;

    @Pattern(regexp = "(?i)^(AVAILABLE|BUSY|OFFLINE|INACTIVE)$", message = "Invalid partner status")
    private String status = "AVAILABLE";

    @Size(max = 255)
    private String serviceZone;
}
