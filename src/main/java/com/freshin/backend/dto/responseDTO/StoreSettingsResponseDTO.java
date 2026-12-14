package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class StoreSettingsResponseDTO {

    private Long id;

    private String storeName;

    private String supportEmail;

    private String supportPhone;

    private String gstNumber;

    private BigDecimal freeDeliveryThreshold;

    private BigDecimal standardDeliveryFee;

    private Integer sameDayCutoffHour;

    private LocalDateTime updatedAt;
}
