package com.freshin.backend.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.freshin.backend.dto.responseDTO.AnalyticsReportResponseDTO;
import com.freshin.backend.dto.responseDTO.DashboardOverviewResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.dto.responseDTO.VendorListingResponseDTO;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.Product;
import com.freshin.backend.repository.OrderItemRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.ProductRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.VendorListingRepository;

@Service
public class DashboardAnalyticsService {

    private static final int OVERVIEW_RECENT_LIMIT = 8;
    private static final int ANALYTICS_TOP_PRODUCTS_LIMIT = 10;

    private static final List<String> PENDING_ORDER_STATUSES = List.of(
            "PENDING", "CONFIRMED", "PROCESSING", "PACKED"
    );

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final VendorListingRepository vendorListingRepository;
    private final OrderService orderService;

    public DashboardAnalyticsService(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            ProductRepository productRepository,
            UserRepository userRepository,
            VendorListingRepository vendorListingRepository,
            OrderService orderService) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.productRepository = productRepository;
        this.userRepository = userRepository;
        this.vendorListingRepository = vendorListingRepository;
        this.orderService = orderService;
    }

    @Transactional(readOnly = true)
    public DashboardOverviewResponseDTO getOverview() {
        DashboardOverviewResponseDTO dto = new DashboardOverviewResponseDTO();
        dto.setTotalRevenue(orderRepository.sumPaidRevenue());
        dto.setTotalOrders(orderRepository.count());
        dto.setTotalProducts(productRepository.count());
        dto.setTotalCustomers(userRepository.countByRoleName("CUSTOMER"));
        dto.setPendingOrders(orderRepository.countByStatusIn(PENDING_ORDER_STATUSES));
        dto.setLowStockProducts(vendorListingRepository.countLowOrOutOfStock());

        List<Long> recentOrderIds = orderRepository.findRecentOrderIds(PageRequest.of(0, OVERVIEW_RECENT_LIMIT));
        List<OrderResponseDTO> recentOrders = recentOrderIds.isEmpty()
                ? List.of()
                : orderService.toOrderResponseDTOs(
                        orderRepository.findWithDetailsByIdInOrderByCreatedAtDesc(recentOrderIds));
        dto.setRecentOrders(recentOrders);

        List<VendorListingResponseDTO> lowStockAlerts = vendorListingRepository
                .findLowOrOutOfStock(PageRequest.of(0, OVERVIEW_RECENT_LIMIT))
                .stream()
                .map(InventoryService::toVendorListingResponseDTO)
                .toList();
        dto.setLowStockAlerts(lowStockAlerts);

        return dto;
    }

    @Transactional(readOnly = true)
    public AnalyticsReportResponseDTO getAnalytics(String period) {
        String normalizedPeriod = normalizePeriod(period);
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime start = resolveStartTime(normalizedPeriod, now);

        List<Order> ordersInRange = orderRepository.findByCreatedAtBetweenOrderByCreatedAtAsc(start, now);

        BigDecimal totalRevenue = BigDecimal.ZERO;
        long eligibleOrderCount = 0;
        long deliveredCount = 0;
        long cancelledCount = 0;

        boolean groupByMonth = "1Y".equals(normalizedPeriod);
        Map<String, SeriesAccumulator> seriesMap = initializeSeriesBuckets(normalizedPeriod, start.toLocalDate(), now.toLocalDate());

        for (Order order : ordersInRange) {
            String status = order.getStatus() != null ? order.getStatus().trim().toUpperCase(Locale.ROOT) : "PENDING";
            if ("CANCELLED".equals(status)) {
                cancelledCount++;
                continue;
            }
            if ("DELIVERED".equals(status)) {
                deliveredCount++;
            }
            if (!isFinanciallyEligible(order)) {
                continue;
            }

            eligibleOrderCount++;
            BigDecimal amount = order.getTotalAmount() != null ? order.getTotalAmount() : BigDecimal.ZERO;
            totalRevenue = totalRevenue.add(amount);

            if (order.getCreatedAt() != null) {
                String label = groupByMonth
                        ? YearMonth.from(order.getCreatedAt()).format(DateTimeFormatter.ofPattern("MMM yyyy"))
                        : order.getCreatedAt().toLocalDate().format(DateTimeFormatter.ofPattern("dd MMM"));
                SeriesAccumulator acc = seriesMap.computeIfAbsent(label, ignored -> new SeriesAccumulator());
                acc.revenue = acc.revenue.add(amount);
                acc.orders++;
                if (order.getUser() != null) {
                    acc.customerIds.add(order.getUser().getId());
                }
            }
        }

        BigDecimal averageOrderValue = eligibleOrderCount > 0
                ? totalRevenue.divide(BigDecimal.valueOf(eligibleOrderCount), 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        List<Object[]> customerStats = orderRepository.countQualifyingOrdersByUserInRange(start, now);
        long customersWithOrders = 0;
        long repeatCustomers = 0;
        for (Object[] row : customerStats) {
            long orderCount = row[1] instanceof Number num ? num.longValue() : 0L;
            if (orderCount > 0) {
                customersWithOrders++;
                if (orderCount >= 2) {
                    repeatCustomers++;
                }
            }
        }
        double repeatCustomerRate = customersWithOrders > 0
                ? BigDecimal.valueOf((repeatCustomers * 100.0) / customersWithOrders)
                        .setScale(2, RoundingMode.HALF_UP)
                        .doubleValue()
                : 0.0;

        List<AnalyticsReportResponseDTO.TimeSeriesPoint> revenueSeries = new ArrayList<>();
        for (Map.Entry<String, SeriesAccumulator> entry : seriesMap.entrySet()) {
            SeriesAccumulator acc = entry.getValue();
            revenueSeries.add(new AnalyticsReportResponseDTO.TimeSeriesPoint(
                    entry.getKey(),
                    acc.revenue,
                    acc.orders,
                    acc.customerIds.size()
            ));
        }

        List<AnalyticsReportResponseDTO.CategorySalesPoint> categorySales = orderItemRepository
                .aggregateCategorySalesInRange(start, now)
                .stream()
                .map(row -> new AnalyticsReportResponseDTO.CategorySalesPoint(
                        row[0] != null ? row[0].toString() : "Uncategorized",
                        row[1] instanceof BigDecimal sales ? sales : BigDecimal.ZERO,
                        row[2] instanceof Number ordCount ? ordCount.longValue() : 0L
                ))
                .toList();

        List<Object[]> topRows = orderItemRepository.aggregateTopSellingProductsInRange(
                start,
                now,
                PageRequest.of(0, ANALYTICS_TOP_PRODUCTS_LIMIT));
        Map<Long, String> productNames = new LinkedHashMap<>();
        List<Long> topProductIds = topRows.stream()
                .map(row -> ((Number) row[0]).longValue())
                .toList();
        if (!topProductIds.isEmpty()) {
            for (Product product : productRepository.findAllById(topProductIds)) {
                productNames.put(product.getId(), product.getName());
            }
        }

        List<AnalyticsReportResponseDTO.TopSellingProductPoint> topSellingProducts = topRows.stream()
                .map(row -> {
                    Long productId = ((Number) row[0]).longValue();
                    long unitsSold = row[1] instanceof Number qty ? qty.longValue() : 0L;
                    BigDecimal revenue = row[2] instanceof BigDecimal rev ? rev : BigDecimal.ZERO;
                    return new AnalyticsReportResponseDTO.TopSellingProductPoint(
                            productId,
                            productNames.getOrDefault(productId, "Product #" + productId),
                            unitsSold,
                            revenue
                    );
                })
                .toList();

        AnalyticsReportResponseDTO report = new AnalyticsReportResponseDTO();
        report.setPeriod(normalizedPeriod);
        report.setAverageOrderValue(averageOrderValue);
        report.setDeliveredOrders(deliveredCount);
        report.setCancelledOrders(cancelledCount);
        report.setRepeatCustomerRate(repeatCustomerRate);
        report.setRevenueSeries(revenueSeries);
        report.setCategorySales(categorySales);
        report.setTopSellingProducts(topSellingProducts);
        return report;
    }

    private boolean isFinanciallyEligible(Order order) {
        if (order == null) {
            return false;
        }
        String status = order.getStatus() != null ? order.getStatus().trim().toUpperCase(Locale.ROOT) : "";
        String paymentStatus = order.getPaymentStatus() != null
                ? order.getPaymentStatus().trim().toUpperCase(Locale.ROOT)
                : "";
        return !"CANCELLED".equals(status) && "PAID".equals(paymentStatus);
    }

    private String normalizePeriod(String period) {
        if (period == null || period.isBlank()) {
            return "30D";
        }
        String normalized = period.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "7D", "30D", "90D", "1Y" -> normalized;
            default -> "30D";
        };
    }

    private LocalDateTime resolveStartTime(String period, LocalDateTime now) {
        return switch (period) {
            case "7D" -> now.minusDays(6).toLocalDate().atStartOfDay();
            case "90D" -> now.minusDays(89).toLocalDate().atStartOfDay();
            case "1Y" -> now.minusMonths(11).withDayOfMonth(1).toLocalDate().atStartOfDay();
            default -> now.minusDays(29).toLocalDate().atStartOfDay();
        };
    }

    private Map<String, SeriesAccumulator> initializeSeriesBuckets(
            String period,
            LocalDate startDate,
            LocalDate endDate) {
        Map<String, SeriesAccumulator> buckets = new LinkedHashMap<>();
        if ("1Y".equals(period)) {
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("MMM yyyy");
            YearMonth cursor = YearMonth.from(startDate);
            YearMonth endMonth = YearMonth.from(endDate);
            while (!cursor.isAfter(endMonth)) {
                buckets.put(cursor.format(fmt), new SeriesAccumulator());
                cursor = cursor.plusMonths(1);
            }
        } else {
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd MMM");
            LocalDate cursor = startDate;
            while (!cursor.isAfter(endDate)) {
                buckets.put(cursor.format(fmt), new SeriesAccumulator());
                cursor = cursor.plusDays(1);
            }
        }
        return buckets;
    }

    private static class SeriesAccumulator {
        BigDecimal revenue = BigDecimal.ZERO;
        long orders = 0L;
        Set<Long> customerIds = new LinkedHashSet<>();
    }
}
