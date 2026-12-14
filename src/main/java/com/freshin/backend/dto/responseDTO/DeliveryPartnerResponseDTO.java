package com.freshin.backend.dto.responseDTO;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class DeliveryPartnerResponseDTO {

    private Long id;

    private String name;

    private String phone;

    private String email;

    private String vehicleType;

    private String status;

    private String serviceZone;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
