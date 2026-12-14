
package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class OrderResponseDTO {

    private Long id;

    private String orderNumber;

    private Long userId;

    private String customerName;

    private String customerMobile;

    private Long marketId;

    private String marketCode;

    private String marketName;

    private BigDecimal subtotal;

    private BigDecimal deliveryFee;

    private BigDecimal discountAmount;

    private BigDecimal totalAmount;

    private String couponCode;

    private String status;

    private String paymentMethod;

    private String paymentStatus;

    private String estimatedDelivery;

    // Delivery address snapshot
    private String deliveryFullName;

    private String deliveryMobileNumber;

    private String deliveryHouseNo;

    private String deliveryStreetArea;

    private String deliveryCity;

    private String deliveryState;

    private String deliveryPinCode;

    private String deliveryInstructions;

    private List<OrderItemResponseDTO> items;

    private OrderDeliveryResponseDTO delivery;

    private List<OrderStatusHistoryResponseDTO> statusHistory;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
