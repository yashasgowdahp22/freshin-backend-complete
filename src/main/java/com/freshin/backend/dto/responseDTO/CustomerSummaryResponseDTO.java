package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class CustomerSummaryResponseDTO {

    private Long id;

    private String fullName;

    private String email;

    private String mobile;

    private String status;

    private Long preferredMarketId;

    private String preferredMarketLabel;

    private long totalOrders;

    private BigDecimal totalSpend;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
