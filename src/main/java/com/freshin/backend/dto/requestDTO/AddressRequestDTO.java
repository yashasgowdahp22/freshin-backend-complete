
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
public class AddressRequestDTO {

    @NotBlank(message = "Full name is required")
    @Size(min = 2, max = 100, message = "Full name must be at least 2 characters")
    private String fullName;

    @NotBlank(message = "Mobile number is required")
    @Pattern(regexp = "^[6-9]\\d{9}$", message = "Enter a valid 10-digit Indian mobile number")
    private String mobileNumber;

    @NotBlank(message = "House / Flat number is required")
    @Size(max = 100)
    private String houseNo;

    @NotBlank(message = "Street / Area is required")
    @Size(min = 3, max = 255, message = "Street / Area must be at least 3 characters")
    private String streetArea;

    @NotBlank(message = "City is required")
    @Size(min = 2, max = 100)
    private String city;

    @NotBlank(message = "State is required")
    @Size(min = 2, max = 100)
    private String state;

    @NotBlank(message = "PIN code is required")
    @Pattern(regexp = "^\\d{6}$", message = "Enter a valid 6-digit PIN code")
    private String pinCode;

    @Size(max = 500)
    private String instructions;

    @Size(max = 30)
    private String label = "Home";

    private Boolean isDefault = false;
}
