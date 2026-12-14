package com.freshin.backend.dto.responseDTO;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class OrderDeliveryResponseDTO {

    private Long id;

    private Long orderId;

    private String orderNumber;

    private String customerName;

    private String customerMobile;

    private String deliveryAddress;

    private Long deliveryPartnerId;

    private String deliveryPartnerName;

    private String deliveryPartnerPhone;

    private String deliveryPartnerVehicle;

    private String status;

    private LocalDateTime assignedAt;

    private LocalDateTime estimatedDeliveryTime;

    private LocalDateTime pickedUpAt;

    private LocalDateTime deliveredAt;

    private String deliveryNotes;
}
