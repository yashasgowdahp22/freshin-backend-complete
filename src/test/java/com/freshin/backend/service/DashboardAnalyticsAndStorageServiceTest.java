package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.ImageUploadRequestDTO;
import com.freshin.backend.dto.requestDTO.StoreSettingsRequestDTO;
import com.freshin.backend.dto.responseDTO.AnalyticsReportResponseDTO;
import com.freshin.backend.dto.responseDTO.CustomerSummaryResponseDTO;
import com.freshin.backend.dto.responseDTO.DashboardOverviewResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.dto.responseDTO.StoreSettingsResponseDTO;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.OrderItem;
import com.freshin.backend.entity.Product;
import com.freshin.backend.entity.Role;
import com.freshin.backend.entity.Supplier;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.UserRole;
import com.freshin.backend.entity.UserRoleId;
import com.freshin.backend.entity.VendorListing;
import com.freshin.backend.repository.CategoryRepository;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.ProductRepository;
import com.freshin.backend.repository.RoleRepository;
import com.freshin.backend.repository.SupplierRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.UserRoleRepository;
import com.freshin.backend.repository.VendorListingRepository;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class DashboardAnalyticsAndStorageServiceTest {

    @Autowired
    private DashboardAnalyticsService dashboardAnalyticsService;
    @Autowired
    private StoreSettingsService storeSettingsService;
    @Autowired
    private UserService userService;
    @Autowired
    private MarketRepository marketRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRoleRepository userRoleRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private SupplierRepository supplierRepository;
    @Autowired
    private VendorListingRepository vendorListingRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @TempDir
    Path tempUploadDir;

    @Test
    void storeSettingsPersistsAndUpdatesThresholds() {
        StoreSettingsResponseDTO initial = storeSettingsService.getSettings();
        assertThat(initial.getStoreName()).isEqualTo("Fresh.in");

        StoreSettingsRequestDTO update = new StoreSettingsRequestDTO();
        update.setStoreName("Fresh.in Organics");
        update.setSupportEmail("care@fresh.in");
        update.setSupportPhone("1800-555-0100");
        update.setGstNumber("36AAACF1234K1Z5");
        update.setFreeDeliveryThreshold(new BigDecimal("399.00"));
        update.setStandardDeliveryFee(new BigDecimal("35.00"));
        update.setSameDayCutoffHour(15);

        StoreSettingsResponseDTO saved = storeSettingsService.updateSettings(update);
        assertThat(saved.getFreeDeliveryThreshold()).isEqualByComparingTo("399.00");
        assertThat(saved.getSameDayCutoffHour()).isEqualTo(15);

        StoreSettingsRequestDTO omittedCutoffUpdate = new StoreSettingsRequestDTO();
        omittedCutoffUpdate.setStoreName("Fresh.in Farm Direct");
        omittedCutoffUpdate.setSupportEmail("support@fresh.in");
        omittedCutoffUpdate.setSupportPhone("1800-555-0199");
        omittedCutoffUpdate.setGstNumber("36AAACF1234K1Z9");
        omittedCutoffUpdate.setFreeDeliveryThreshold(new BigDecimal("499.00"));
        omittedCutoffUpdate.setStandardDeliveryFee(new BigDecimal("29.00"));
        omittedCutoffUpdate.setSameDayCutoffHour(null);

        StoreSettingsResponseDTO updated = storeSettingsService.updateSettings(omittedCutoffUpdate);
        assertThat(updated.getStoreName()).isEqualTo("Fresh.in Farm Direct");
        assertThat(updated.getFreeDeliveryThreshold()).isEqualByComparingTo("499.00");
        assertThat(updated.getStandardDeliveryFee()).isEqualByComparingTo("29.00");
        assertThat(updated.getSameDayCutoffHour()).isEqualTo(15);
    }

    @Test
    void storeSettingsInitializesDefaultCutoffWhenOmittedOnFirstSave() {
        StoreSettingsRequestDTO firstSave = new StoreSettingsRequestDTO();
        firstSave.setStoreName("Fresh.in First Save");
        firstSave.setSupportEmail("hello@fresh.in");
        firstSave.setSupportPhone("1800-555-0200");
        firstSave.setFreeDeliveryThreshold(new BigDecimal("250.00"));
        firstSave.setStandardDeliveryFee(new BigDecimal("25.00"));
        firstSave.setSameDayCutoffHour(null);

        StoreSettingsResponseDTO saved = storeSettingsService.updateSettings(firstSave);
        assertThat(saved.getStoreName()).isEqualTo("Fresh.in First Save");
        assertThat(saved.getSameDayCutoffHour()).isEqualTo(14);
    }

    @Test
    void dashboardAndAnalyticsAggregateRealDatabaseOrdersAndListings() {
        long baselineCustomers = userRepository.countByRoleName("CUSTOMER");

        Market market = new Market();
        market.setCode("HYD");
        market.setName("Hyderabad");
        market.setLabel("Hyderabad, Telangana");
        market.setHubName("Bowenpally Hub");
        market.setCity("Hyderabad");
        market.setState("Telangana");
        market.setPincode("500009");
        market.setActive(true);
        market = marketRepository.save(market);

        Role customerRole = roleRepository.findByNameIgnoreCase("CUSTOMER")
                .orElseGet(() -> {
                    Role role = new Role();
                    role.setName("CUSTOMER");
                    return roleRepository.save(role);
                });

        User customer = new User();
        customer.setFullName("Analytics Customer");
        customer.setEmail("ana@fresh.in");
        customer.setMobile("9876503001");
        customer.setPassword("$2a$10$dummyhash");
        customer.setPreferredMarket(market);
        customer.setStatus("ACTIVE");
        customer = userRepository.save(customer);

        UserRole userRole = new UserRole();
        userRole.setId(new UserRoleId(customer.getId(), customerRole.getId()));
        userRole.setUser(customer);
        userRole.setRole(customerRole);
        userRoleRepository.save(userRole);

        Category cat = new Category();
        cat.setName("Vegetables");
        cat.setEnabled(true);
        cat = categoryRepository.save(cat);

        Product tomato = new Product();
        tomato.setName("Desi Tomato");
        tomato.setCategory(cat);
        tomato.setActive(true);
        tomato = productRepository.save(tomato);

        Supplier supplier = new Supplier();
        supplier.setName("Local Farm");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        VendorListing listing = new VendorListing();
        listing.setProduct(tomato);
        listing.setSupplier(supplier);
        listing.setMarket(market);
        listing.setPrice(new BigDecimal("50.00"));
        listing.setUnit("1 kg");
        listing.setStockQuantity(3);
        listing.setLowStockThreshold(5);
        listing.setAvailable(true);
        listing = vendorListingRepository.save(listing);

        createSampleOrder("ORD-ANA-1", customer, market, listing, "DELIVERED", 4, "200.00");
        createSampleOrder("ORD-ANA-2", customer, market, listing, "PENDING", 2, "100.00");
        createSampleOrder("ORD-ANA-3", customer, market, listing, "CANCELLED", 1, "50.00");

        DashboardOverviewResponseDTO overview = dashboardAnalyticsService.getOverview();
        assertThat(overview.getTotalRevenue()).isEqualByComparingTo("200.00");
        assertThat(overview.getTotalOrders()).isEqualTo(3L);
        assertThat(overview.getPendingOrders()).isEqualTo(1L);
        assertThat(overview.getLowStockProducts()).isEqualTo(1L);
        assertThat(overview.getTotalCustomers()).isEqualTo(baselineCustomers + 1L);

        AnalyticsReportResponseDTO report = dashboardAnalyticsService.getAnalytics("7d");
        assertThat(report.getDeliveredOrders()).isEqualTo(1L);
        assertThat(report.getCancelledOrders()).isEqualTo(1L);
        assertThat(report.getAverageOrderValue()).isEqualByComparingTo("200.00");
        assertThat(report.getRepeatCustomerRate()).isEqualTo(100.0);
        assertThat(report.getTopSellingProducts()).hasSize(1);
        assertThat(report.getTopSellingProducts().get(0).getUnitsSold()).isEqualTo(4L);
    }

    @Test
    void dashboardAndAnalyticsIncludeOnlySettledPaidNonCancelledOrdersAcrossAllMetrics() {
        Market market = createTestMarket("BLR", "Bengaluru");
        Role customerRole = getOrCreateCustomerRole();
        User customerA = createTestCustomer("Customer A", "cust.a@fresh.in", "9876503101", market, customerRole);
        User customerB = createTestCustomer("Customer B", "cust.b@fresh.in", "9876503102", market, customerRole);

        Category fruits = createTestCategory("Fruits");
        Category vegetables = createTestCategory("Vegetables");
        Product apple = createTestProduct("Shimla Apple", fruits);
        Product spinach = createTestProduct("Fresh Spinach", vegetables);
        Supplier supplier = createTestSupplier("Deccan Growers");
        VendorListing appleListing = createTestListing(apple, supplier, market, "100.00", 50, 5);
        VendorListing spinachListing = createTestListing(spinach, supplier, market, "40.00", 50, 5);

        // 1. Settled paid online order -> ELIGIBLE (100.00)
        createOrderWithPayment("ORD-FIN-1", customerA, market, appleListing, "CONFIRMED", "UPI", "PAID", 1, "100.00");
        // 2. Settled COD order (DELIVERED + PAID) -> ELIGIBLE (200.00)
        createOrderWithPayment("ORD-FIN-2", customerA, market, appleListing, "DELIVERED", "COD", "PAID", 2, "200.00");
        // 3. Pending online payment -> EXCLUDED
        createOrderWithPayment("ORD-FIN-3", customerA, market, spinachListing, "PENDING", "UPI", "PENDING", 5, "200.00");
        // 4. Failed online payment -> EXCLUDED
        createOrderWithPayment("ORD-FIN-4", customerA, market, spinachListing, "PENDING", "CARD", "FAILED", 4, "160.00");
        // 5. Unsettled COD order (OUT_FOR_DELIVERY + COD_PENDING) -> EXCLUDED
        createOrderWithPayment("ORD-FIN-5", customerB, market, spinachListing, "OUT_FOR_DELIVERY", "COD", "COD_PENDING", 3, "120.00");
        // 6. DELIVERED COD order WITHOUT PAID confirmation (e.g., anomalous COD_PENDING) -> EXCLUDED
        createOrderWithPayment("ORD-FIN-6", customerB, market, spinachListing, "DELIVERED", "COD", "COD_PENDING", 2, "80.00");
        // 7. Cancelled order even with REFUND_PENDING / PAID_NEEDS_REFUND -> EXCLUDED
        createOrderWithPayment("ORD-FIN-7", customerB, market, appleListing, "CANCELLED", "UPI", "REFUND_PENDING", 6, "600.00");
        createOrderWithPayment("ORD-FIN-8", customerB, market, appleListing, "CANCELLED", "CARD", "PAID_NEEDS_REFUND", 1, "100.00");

        DashboardOverviewResponseDTO overview = dashboardAnalyticsService.getOverview();
        assertThat(overview.getTotalRevenue()).isEqualByComparingTo("300.00");

        AnalyticsReportResponseDTO report = dashboardAnalyticsService.getAnalytics("30d");
        // Eligible orders: ORD-FIN-1 (100.00) + ORD-FIN-2 (200.00) = 300.00 / 2 = 150.00
        assertThat(report.getAverageOrderValue()).isEqualByComparingTo("150.00");

        BigDecimal seriesRevenueSum = report.getRevenueSeries().stream()
                .map(AnalyticsReportResponseDTO.TimeSeriesPoint::getRevenue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long seriesOrdersSum = report.getRevenueSeries().stream()
                .mapToLong(AnalyticsReportResponseDTO.TimeSeriesPoint::getOrders)
                .sum();
        assertThat(seriesRevenueSum).isEqualByComparingTo("300.00");
        assertThat(seriesOrdersSum).isEqualTo(2L);

        // Only Fruits has financially eligible orders (3 units, 300.00 across 2 orders); Vegetables is excluded
        assertThat(report.getCategorySales()).hasSize(1);
        assertThat(report.getCategorySales().get(0).getCategory()).isEqualTo("Fruits");
        assertThat(report.getCategorySales().get(0).getSales()).isEqualByComparingTo("300.00");
        assertThat(report.getCategorySales().get(0).getOrders()).isEqualTo(2L);

        assertThat(report.getTopSellingProducts()).hasSize(1);
        assertThat(report.getTopSellingProducts().get(0).getProductId()).isEqualTo(apple.getId());
        assertThat(report.getTopSellingProducts().get(0).getUnitsSold()).isEqualTo(3L);
        assertThat(report.getTopSellingProducts().get(0).getRevenue()).isEqualByComparingTo("300.00");

        // Customer total spending reflects only financially eligible settled/paid orders
        CustomerSummaryResponseDTO summaryA = userService.getCustomerById(customerA.getId());
        CustomerSummaryResponseDTO summaryB = userService.getCustomerById(customerB.getId());
        assertThat(summaryA.getTotalSpend()).isEqualByComparingTo("300.00");
        assertThat(summaryB.getTotalSpend()).isEqualByComparingTo("0.00");
    }

    @Test
    void analyticsDateRangesFilterSeriesCategoryTopProductsAndRepeatCustomerRate() {
        Market market = createTestMarket("MUM", "Mumbai");
        Role customerRole = getOrCreateCustomerRole();
        User alice = createTestCustomer("Alice Range", "alice.range@fresh.in", "9876503201", market, customerRole);
        User bob = createTestCustomer("Bob Cancel", "bob.cancel@fresh.in", "9876503202", market, customerRole);

        Category fruits = createTestCategory("Exotic Fruits");
        Category herbs = createTestCategory("Herbs");
        Category grains = createTestCategory("Millets");
        Category dairy = createTestCategory("Farm Dairy");

        Product mango = createTestProduct("Alphonso Mango", fruits);
        Product basil = createTestProduct("Sweet Basil", herbs);
        Product ragi = createTestProduct("Organic Ragi", grains);
        Product ghee = createTestProduct("A2 Ghee", dairy);

        Supplier supplier = createTestSupplier("Konkan Farms");
        VendorListing mangoL = createTestListing(mango, supplier, market, "150.00", 50, 5);
        VendorListing basilL = createTestListing(basil, supplier, market, "50.00", 50, 5);
        VendorListing ragiL = createTestListing(ragi, supplier, market, "80.00", 50, 5);
        VendorListing gheeL = createTestListing(ghee, supplier, market, "400.00", 50, 5);

        LocalDateTime now = LocalDateTime.now();

        // Within 7d (2 days ago): Alice paid 300.00 (mango) + Bob paid 50.00 (basil) + Bob CANCELLED 400.00 (ghee)
        Order o7dAlice = createOrderWithPayment("ORD-R-7A", alice, market, mangoL, "DELIVERED", "COD", "PAID", 2, "300.00");
        Order o7dBob = createOrderWithPayment("ORD-R-7B", bob, market, basilL, "CONFIRMED", "UPI", "PAID", 1, "50.00");
        Order o7dBobCancelled = createOrderWithPayment("ORD-R-7BC", bob, market, gheeL, "CANCELLED", "UPI", "REFUND_PENDING", 1, "400.00");

        // Within 30d only (15 days ago): Alice second paid order (basil 200.00) -> makes Alice repeat in 30d, NOT in 7d
        Order o30dAlice = createOrderWithPayment("ORD-R-30A", alice, market, basilL, "CONFIRMED", "UPI", "PAID", 4, "200.00");

        // Within 90d only (60 days ago): Bob second paid order (ragi 320.00) -> makes Bob repeat in 90d too
        Order o90dBob = createOrderWithPayment("ORD-R-90B", bob, market, ragiL, "DELIVERED", "COD", "PAID", 4, "320.00");

        // Within 1y only (200 days ago): Alice paid (ghee 800.00)
        Order o1yAlice = createOrderWithPayment("ORD-R-1YA", alice, market, gheeL, "CONFIRMED", "CARD", "PAID", 2, "800.00");

        // Outside 1y (400 days ago): excluded from all periods including 1y
        Order oOld = createOrderWithPayment("ORD-R-OLD", bob, market, gheeL, "DELIVERED", "COD", "PAID", 10, "4000.00");

        backdateOrder(o7dAlice.getId(), now.minusDays(2));
        backdateOrder(o7dBob.getId(), now.minusDays(1));
        backdateOrder(o7dBobCancelled.getId(), now.minusDays(1));
        backdateOrder(o30dAlice.getId(), now.minusDays(15));
        backdateOrder(o90dBob.getId(), now.minusDays(60));
        backdateOrder(o1yAlice.getId(), now.minusDays(200));
        backdateOrder(oOld.getId(), now.minusDays(400));
        entityManager.flush();
        entityManager.clear();

        // 7d: only 350.00 (mango 300 + basil 50). Bob's cancelled order must NOT make Bob a repeat customer -> 0.0%
        AnalyticsReportResponseDTO r7 = dashboardAnalyticsService.getAnalytics("7d");
        assertThat(sumSeriesRevenue(r7)).isEqualByComparingTo("350.00");
        assertThat(r7.getAverageOrderValue()).isEqualByComparingTo("175.00");
        assertThat(r7.getRepeatCustomerRate()).isEqualTo(0.0);
        assertThat(r7.getCancelledOrders()).isEqualTo(1L);
        assertThat(r7.getCategorySales())
                .extracting(AnalyticsReportResponseDTO.CategorySalesPoint::getCategory)
                .containsExactlyInAnyOrder("Exotic Fruits", "Herbs");
        assertThat(r7.getTopSellingProducts())
                .extracting(AnalyticsReportResponseDTO.TopSellingProductPoint::getProductName)
                .containsExactly("Alphonso Mango", "Sweet Basil");

        // 30d: adds o30dAlice (200.00 basil -> total 550.00). Alice=2 orders, Bob=1 non-cancelled order -> 50.0% repeat
        AnalyticsReportResponseDTO r30 = dashboardAnalyticsService.getAnalytics("30d");
        assertThat(sumSeriesRevenue(r30)).isEqualByComparingTo("550.00");
        assertThat(r30.getRepeatCustomerRate()).isEqualTo(50.0);
        assertThat(r30.getTopSellingProducts().get(0).getProductName()).isEqualTo("Sweet Basil");
        assertThat(r30.getTopSellingProducts().get(0).getUnitsSold()).isEqualTo(5L);

        // 90d: adds o90dBob (320.00 Millets -> total 870.00). Both Alice and Bob have 2 non-cancelled orders -> 100.0%
        AnalyticsReportResponseDTO r90 = dashboardAnalyticsService.getAnalytics("90d");
        assertThat(sumSeriesRevenue(r90)).isEqualByComparingTo("870.00");
        assertThat(r90.getRepeatCustomerRate()).isEqualTo(100.0);
        assertThat(r90.getCategorySales())
                .extracting(AnalyticsReportResponseDTO.CategorySalesPoint::getCategory)
                .containsExactlyInAnyOrder("Exotic Fruits", "Herbs", "Millets");

        // 1y: adds o1yAlice (800.00 Farm Dairy -> total 1670.00); excludes oOld (4000.00 from 400 days ago)
        AnalyticsReportResponseDTO r1y = dashboardAnalyticsService.getAnalytics("1y");
        assertThat(sumSeriesRevenue(r1y)).isEqualByComparingTo("1670.00");
        assertThat(r1y.getCategorySales())
                .extracting(AnalyticsReportResponseDTO.CategorySalesPoint::getCategory)
                .containsExactlyInAnyOrder("Exotic Fruits", "Herbs", "Millets", "Farm Dairy");
    }

    @Test
    void overviewQueriesReturnBoundedTopEightWithoutLoadingAllOrdersIntoMemory() {
        Market market = createTestMarket("CHN", "Chennai");
        Role customerRole = getOrCreateCustomerRole();
        User customer = createTestCustomer("Bounded Customer", "bound@fresh.in", "9876503301", market, customerRole);
        Category cat = createTestCategory("Greens");
        Supplier supplier = createTestSupplier("Cauvery Produce");

        // Create 10 low-stock listings (stock 0..9, threshold 15) + 2 healthy listings (stock 50, threshold 5)
        List<VendorListing> listings = new java.util.ArrayList<>();
        for (int i = 0; i < 10; i++) {
            Product p = createTestProduct("Low Stock Product " + i, cat);
            listings.add(createTestListing(p, supplier, market, "30.00", i, 15));
        }
        Product healthyP = createTestProduct("Healthy Product", cat);
        VendorListing healthyListing = createTestListing(healthyP, supplier, market, "60.00", 50, 5);

        // Create 12 orders with distinct created_at timestamps so newest 8 are deterministic
        LocalDateTime base = LocalDateTime.now().minusHours(20);
        for (int i = 1; i <= 12; i++) {
            Order ord = createOrderWithPayment(
                    String.format("ORD-BND-%02d", i),
                    customer,
                    market,
                    healthyListing,
                    "DELIVERED",
                    "COD",
                    "PAID",
                    1,
                    "60.00");
            backdateOrder(ord.getId(), base.plusHours(i));
        }

        entityManager.flush();
        entityManager.clear();

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        DashboardOverviewResponseDTO overview = dashboardAnalyticsService.getOverview();

        assertThat(overview.getTotalOrders()).isEqualTo(12L);
        assertThat(overview.getLowStockProducts()).isEqualTo(10L);
        assertThat(overview.getRecentOrders()).hasSize(8);
        assertThat(overview.getRecentOrders())
                .extracting(OrderResponseDTO::getOrderNumber)
                .containsExactly(
                        "ORD-BND-12", "ORD-BND-11", "ORD-BND-10", "ORD-BND-09",
                        "ORD-BND-08", "ORD-BND-07", "ORD-BND-06", "ORD-BND-05");
        assertThat(overview.getLowStockAlerts()).hasSize(8);
        assertThat(overview.getLowStockAlerts())
                .extracting(com.freshin.backend.dto.responseDTO.VendorListingResponseDTO::getStockQuantity)
                .containsExactly(0, 1, 2, 3, 4, 5, 6, 7);

        // Verify Hibernate only materialized the bounded 8 recent orders (never all 12) and bounded 8 listings
        long loadedOrders = stats.getEntityStatistics(Order.class.getName()).getLoadCount()
                + stats.getEntityStatistics(Order.class.getName()).getFetchCount();
        assertThat(loadedOrders).isLessThanOrEqualTo(8L);
    }

    @Test
    void repeatCustomerRateQualifiesOnlyValidPaidAndActiveCodOrdersAndExcludesPaidNeedsRefundFromRevenue() {
        Market market = createTestMarket("DEL", "New Delhi");
        Role customerRole = getOrCreateCustomerRole();

        User custRepeatOnlineAndCod = createTestCustomer("Cust Repeat 1", "rep1@fresh.in", "9876503401", market, customerRole);
        User custRepeatPaidOrders = createTestCustomer("Cust Repeat 2", "rep2@fresh.in", "9876503402", market, customerRole);
        User custOnePaidOneFailed = createTestCustomer("Cust NonRepeat", "nonrep@fresh.in", "9876503403", market, customerRole);
        User custDateBoundary = createTestCustomer("Cust Boundary", "boundrep@fresh.in", "9876503404", market, customerRole);
        User custFailedAndReconcileOnly = createTestCustomer("Cust Excluded", "excl@fresh.in", "9876503405", market, customerRole);

        Category fruits = createTestCategory("Tropical Fruits");
        Product mango = createTestProduct("Kesar Mango", fruits);
        Supplier supplier = createTestSupplier("Gujarat Orchards");
        VendorListing mangoListing = createTestListing(mango, supplier, market, "100.00", 100, 10);

        LocalDateTime now = LocalDateTime.now();

        // Cust 1: 1 paid CONFIRMED online + 1 valid active COD_PENDING -> 2 qualifying (REPEAT); revenue = 100.00
        Order c1Online = createOrderWithPayment("ORD-RC-1A", custRepeatOnlineAndCod, market, mangoListing, "CONFIRMED", "UPI", "PAID", 1, "100.00");
        Order c1CodActive = createOrderWithPayment("ORD-RC-1B", custRepeatOnlineAndCod, market, mangoListing, "PENDING", "COD", "COD_PENDING", 1, "100.00");

        // Cust 2: 1 settled DELIVERED COD (PAID) + 1 paid CONFIRMED online -> 2 qualifying (REPEAT); revenue = 300.00
        Order c2CodPaid = createOrderWithPayment("ORD-RC-2A", custRepeatPaidOrders, market, mangoListing, "DELIVERED", "COD", "PAID", 2, "200.00");
        Order c2CardPaid = createOrderWithPayment("ORD-RC-2B", custRepeatPaidOrders, market, mangoListing, "CONFIRMED", "CARD", "PAID", 1, "100.00");

        // Cust 3: 1 paid CONFIRMED online + failed online + pending online + cancelled COD -> 1 qualifying (NOT REPEAT); revenue = 100.00
        Order c3Paid = createOrderWithPayment("ORD-RC-3A", custOnePaidOneFailed, market, mangoListing, "CONFIRMED", "UPI", "PAID", 1, "100.00");
        Order c3Failed = createOrderWithPayment("ORD-RC-3B", custOnePaidOneFailed, market, mangoListing, "PENDING", "CARD", "FAILED", 2, "200.00");
        Order c3Pending = createOrderWithPayment("ORD-RC-3C", custOnePaidOneFailed, market, mangoListing, "PENDING", "UPI", "PENDING", 2, "200.00");
        Order c3CancelledCod = createOrderWithPayment("ORD-RC-3D", custOnePaidOneFailed, market, mangoListing, "CANCELLED", "COD", "CANCELLED", 2, "200.00");

        // Cust 4: 1 settled DELIVERED COD inside 7d + 1 paid CONFIRMED online at 15d ago (outside 7d, inside 30d)
        Order c4In7d = createOrderWithPayment("ORD-RC-4A", custDateBoundary, market, mangoListing, "DELIVERED", "COD", "PAID", 1, "100.00");
        Order c4In30d = createOrderWithPayment("ORD-RC-4B", custDateBoundary, market, mangoListing, "CONFIRMED", "UPI", "PAID", 1, "100.00");

        // Cust 5: Only non-qualifying / reconciliation orders (including active CONFIRMED + PAID_NEEDS_REFUND) -> 0 qualifying, 0.00 revenue
        Order c5ActiveNeedsRefund = createOrderWithPayment("ORD-RC-5A", custFailedAndReconcileOnly, market, mangoListing, "CONFIRMED", "UPI", "PAID_NEEDS_REFUND", 5, "500.00");
        Order c5CancelledNeedsRefund = createOrderWithPayment("ORD-RC-5B", custFailedAndReconcileOnly, market, mangoListing, "CANCELLED", "CARD", "PAID_NEEDS_REFUND", 2, "200.00");
        Order c5DeliveredUnpaidCod = createOrderWithPayment("ORD-RC-5C", custFailedAndReconcileOnly, market, mangoListing, "DELIVERED", "COD", "COD_PENDING", 1, "100.00");
        Order c5FailedOnline = createOrderWithPayment("ORD-RC-5D", custFailedAndReconcileOnly, market, mangoListing, "PENDING", "UPI", "FAILED", 1, "100.00");

        backdateOrder(c1Online.getId(), now.minusDays(2));
        backdateOrder(c1CodActive.getId(), now.minusDays(1));
        backdateOrder(c2CodPaid.getId(), now.minusDays(2));
        backdateOrder(c2CardPaid.getId(), now.minusDays(1));
        backdateOrder(c3Paid.getId(), now.minusDays(1));
        backdateOrder(c3Failed.getId(), now.minusDays(1));
        backdateOrder(c3Pending.getId(), now.minusDays(1));
        backdateOrder(c3CancelledCod.getId(), now.minusDays(1));
        backdateOrder(c4In7d.getId(), now.minusDays(1));
        backdateOrder(c4In30d.getId(), now.minusDays(15));
        backdateOrder(c5ActiveNeedsRefund.getId(), now.minusDays(1));
        backdateOrder(c5CancelledNeedsRefund.getId(), now.minusDays(1));
        backdateOrder(c5DeliveredUnpaidCod.getId(), now.minusDays(1));
        backdateOrder(c5FailedOnline.getId(), now.minusDays(1));
        entityManager.flush();
        entityManager.clear();

        // Overview revenue excludes PAID_NEEDS_REFUND (500 + 200), active/unpaid COD_PENDING, pending, failed, cancelled -> 700.00 total
        DashboardOverviewResponseDTO overview = dashboardAnalyticsService.getOverview();
        assertThat(overview.getTotalRevenue()).isEqualByComparingTo("700.00");

        // 7d: qualifying customers = {C1, C2, C3, C4} (4); repeat customers = {C1, C2} (2) -> 50.0%
        // Paid 7d orders = 5 totaling 600.00 -> AOV = 120.00, unitsSold = 6
        AnalyticsReportResponseDTO r7 = dashboardAnalyticsService.getAnalytics("7d");
        assertThat(r7.getRepeatCustomerRate()).isEqualTo(50.0);
        assertThat(sumSeriesRevenue(r7)).isEqualByComparingTo("600.00");
        assertThat(r7.getAverageOrderValue()).isEqualByComparingTo("120.00");
        assertThat(r7.getCategorySales()).hasSize(1);
        assertThat(r7.getCategorySales().get(0).getSales()).isEqualByComparingTo("600.00");
        assertThat(r7.getTopSellingProducts()).hasSize(1);
        assertThat(r7.getTopSellingProducts().get(0).getUnitsSold()).isEqualTo(6L);

        // 30d: C4's 15d order joins -> qualifying customers = 4, repeat = {C1, C2, C4} (3) -> 75.0%; revenue = 700.00
        AnalyticsReportResponseDTO r30 = dashboardAnalyticsService.getAnalytics("30d");
        assertThat(r30.getRepeatCustomerRate()).isEqualTo(75.0);
        assertThat(sumSeriesRevenue(r30)).isEqualByComparingTo("700.00");

        // Customer totalSpend excludes active COD_PENDING, failed, pending, cancelled, and PAID_NEEDS_REFUND
        assertThat(userService.getCustomerById(custRepeatOnlineAndCod.getId()).getTotalSpend()).isEqualByComparingTo("100.00");
        assertThat(userService.getCustomerById(custRepeatPaidOrders.getId()).getTotalSpend()).isEqualByComparingTo("300.00");
        assertThat(userService.getCustomerById(custOnePaidOneFailed.getId()).getTotalSpend()).isEqualByComparingTo("100.00");
        assertThat(userService.getCustomerById(custDateBoundary.getId()).getTotalSpend()).isEqualByComparingTo("200.00");
        assertThat(userService.getCustomerById(custFailedAndReconcileOnly.getId()).getTotalSpend()).isEqualByComparingTo("0.00");
    }

    @Test
    void imageStorageValidatesMagicBytesAndPreventsInvalidPayloads() {
        ImageStorageService storageService = new ImageStorageService(tempUploadDir.toString());

        byte[] minimalPng = new byte[] {
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
        };
        ImageUploadRequestDTO validReq = new ImageUploadRequestDTO();
        validReq.setFilename("../../product.png");
        validReq.setBase64("data:image/png;base64," + Base64.getEncoder().encodeToString(minimalPng));

        String url = storageService.storeBase64Image(validReq);
        assertThat(url).startsWith("/uploads/").endsWith(".png");
        String storedFileName = url.substring("/uploads/".length());
        assertThat(tempUploadDir.resolve(storedFileName)).exists();

        storageService.deleteStoredImage(url);
        assertThat(tempUploadDir.resolve(storedFileName)).doesNotExist();

        ImageUploadRequestDTO svgAttempt = new ImageUploadRequestDTO();
        svgAttempt.setFilename("xss.svg");
        svgAttempt.setBase64(Base64.getEncoder().encodeToString("<svg></svg>".getBytes()));

        assertThatThrownBy(() -> storageService.storeBase64Image(svgAttempt))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    private void createSampleOrder(
            String orderNumber,
            User customer,
            Market market,
            VendorListing listing,
            String status,
            int quantity,
            String total) {
        createOrderWithPayment(
                orderNumber,
                customer,
                market,
                listing,
                status,
                "COD",
                "DELIVERED".equals(status) ? "PAID" : "COD_PENDING",
                quantity,
                total);
    }

    private Order createOrderWithPayment(
            String orderNumber,
            User customer,
            Market market,
            VendorListing listing,
            String status,
            String paymentMethod,
            String paymentStatus,
            int quantity,
            String total) {
        Order order = new Order();
        order.setOrderNumber(orderNumber);
        order.setUser(customer);
        order.setMarket(market);
        order.setDeliveryFullName(customer.getFullName());
        order.setDeliveryMobileNumber(customer.getMobile());
        order.setDeliveryHouseNo("10");
        order.setDeliveryStreetArea("Madhapur");
        order.setDeliveryCity("Hyderabad");
        order.setDeliveryState("Telangana");
        order.setDeliveryPinCode("500081");
        BigDecimal totalAmount = new BigDecimal(total);
        order.setSubtotal(totalAmount);
        order.setDeliveryFee(BigDecimal.ZERO);
        order.setDiscountAmount(BigDecimal.ZERO);
        order.setTotalAmount(totalAmount);
        order.setStatus(status);
        order.setPaymentMethod(paymentMethod);
        order.setPaymentStatus(paymentStatus);

        OrderItem item = new OrderItem();
        item.setOrder(order);
        item.setVendorListing(listing);
        item.setProductName(listing.getProduct().getName());
        item.setSupplierName(listing.getSupplier().getName());
        item.setUnit(listing.getUnit());
        item.setQuantity(quantity);
        item.setUnitPrice(listing.getPrice());
        item.setSubtotal(totalAmount);
        order.getItems().add(item);

        return orderRepository.save(order);
    }

    private void backdateOrder(Long orderId, LocalDateTime createdAt) {
        entityManager.flush();
        entityManager.createNativeQuery("UPDATE orders SET created_at = :ts WHERE id = :id")
                .setParameter("ts", java.sql.Timestamp.valueOf(createdAt))
                .setParameter("id", orderId)
                .executeUpdate();
    }

    private BigDecimal sumSeriesRevenue(AnalyticsReportResponseDTO report) {
        return report.getRevenueSeries().stream()
                .map(AnalyticsReportResponseDTO.TimeSeriesPoint::getRevenue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Market createTestMarket(String code, String name) {
        Market market = new Market();
        market.setCode(code);
        market.setName(name);
        market.setLabel(name + ", India");
        market.setHubName(name + " Hub");
        market.setCity(name);
        market.setState("TS");
        market.setPincode("500009");
        market.setActive(true);
        return marketRepository.save(market);
    }

    private Role getOrCreateCustomerRole() {
        return roleRepository.findByNameIgnoreCase("CUSTOMER")
                .orElseGet(() -> {
                    Role role = new Role();
                    role.setName("CUSTOMER");
                    return roleRepository.save(role);
                });
    }

    private User createTestCustomer(String name, String email, String mobile, Market market, Role role) {
        User user = new User();
        user.setFullName(name);
        user.setEmail(email);
        user.setMobile(mobile);
        user.setPassword("$2a$10$dummyhash");
        user.setPreferredMarket(market);
        user.setStatus("ACTIVE");
        user = userRepository.save(user);

        UserRole userRole = new UserRole();
        userRole.setId(new UserRoleId(user.getId(), role.getId()));
        userRole.setUser(user);
        userRole.setRole(role);
        userRoleRepository.save(userRole);
        return user;
    }

    private Category createTestCategory(String name) {
        Category cat = new Category();
        cat.setName(name);
        cat.setEnabled(true);
        return categoryRepository.save(cat);
    }

    private Product createTestProduct(String name, Category category) {
        Product product = new Product();
        product.setName(name);
        product.setCategory(category);
        product.setActive(true);
        return productRepository.save(product);
    }

    private Supplier createTestSupplier(String name) {
        Supplier supplier = new Supplier();
        supplier.setName(name);
        supplier.setActive(true);
        return supplierRepository.save(supplier);
    }

    private VendorListing createTestListing(
            Product product,
            Supplier supplier,
            Market market,
            String price,
            int stock,
            int lowThreshold) {
        VendorListing listing = new VendorListing();
        listing.setProduct(product);
        listing.setSupplier(supplier);
        listing.setMarket(market);
        listing.setPrice(new BigDecimal(price));
        listing.setUnit("1 kg");
        listing.setStockQuantity(stock);
        listing.setLowStockThreshold(lowThreshold);
        listing.setAvailable(true);
        return vendorListingRepository.save(listing);
    }
}
