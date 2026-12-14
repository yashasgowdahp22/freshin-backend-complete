package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class AnalyticsReportResponseDTO {

    private String period;

    private BigDecimal averageOrderValue;

    private long deliveredOrders;

    private long cancelledOrders;

    private double repeatCustomerRate;

    private List<TimeSeriesPoint> revenueSeries;

    private List<CategorySalesPoint> categorySales;

    private List<TopSellingProductPoint> topSellingProducts;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TimeSeriesPoint {
        private String label;
        private BigDecimal revenue;
        private long orders;
        private long customers;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CategorySalesPoint {
        private String category;
        private BigDecimal sales;
        private long orders;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TopSellingProductPoint {
        private Long productId;
        private String productName;
        private long unitsSold;
        private BigDecimal revenue;
    }
}
