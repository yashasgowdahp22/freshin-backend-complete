package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;
import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class DashboardOverviewResponseDTO {

    private BigDecimal totalRevenue;

    private long totalOrders;

    private long totalProducts;

    private long totalCustomers;

    private long pendingOrders;

    private long lowStockProducts;

    private List<OrderResponseDTO> recentOrders;

    private List<VendorListingResponseDTO> lowStockAlerts;
}
