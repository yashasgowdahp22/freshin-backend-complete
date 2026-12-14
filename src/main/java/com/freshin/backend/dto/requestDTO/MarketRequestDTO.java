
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
public class MarketRequestDTO {

    @NotBlank(message = "Market code is required")
    @Size(max = 20)
    private String code;

    @NotBlank(message = "Market name is required")
    @Size(max = 100)
    private String name;

    @Size(max = 120)
    private String label;

    @Size(max = 150)
    private String hubName;

    @NotBlank(message = "City is required")
    @Size(max = 100)
    private String city;

    @NotBlank(message = "State is required")
    @Size(max = 100)
    private String state;

    @NotBlank(message = "Pincode is required")
    @Pattern(regexp = "^\\d{6}$", message = "Pincode must be a 6-digit number")
    private String pincode;

    private Boolean active = true;

    private Boolean hub = false;
}
