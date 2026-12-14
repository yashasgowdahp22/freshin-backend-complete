package com.freshin.backend.dto.responseDTO;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class MarketResponseDTO {

    private Long id;

    private String code;

    private String name;

    private String label;

    private String hubName;

    private String city;

    private String state;

    private String pincode;

    private Boolean active;

    private Boolean hub;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
