
package com.freshin.backend.dto.responseDTO;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class AddressResponseDTO {

    private Long id;

    private String fullName;

    private String mobileNumber;

    private String houseNo;

    private String streetArea;

    private String city;

    private String state;

    private String pinCode;

    private String instructions;

    private String label;

    private Boolean isDefault;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
