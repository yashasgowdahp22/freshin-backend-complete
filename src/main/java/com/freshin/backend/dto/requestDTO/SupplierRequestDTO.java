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
public class SupplierRequestDTO {

    @NotBlank(message = "Supplier name is required")
    @Size(min = 2, max = 150)
    private String name;

    @Size(max = 150)
    private String contactPerson;

    @Email(message = "Enter a valid email address")
    @Size(max = 150)
    private String email;

    @Pattern(regexp = "^$|^[0-9+\\- ]{10,15}$", message = "Enter a valid phone number")
    private String phone;

    @Size(max = 500)
    private String address;

    private Boolean active = true;
}
