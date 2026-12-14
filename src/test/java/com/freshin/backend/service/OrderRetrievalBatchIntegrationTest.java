package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.DeliveryPartner;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.OrderDelivery;
import com.freshin.backend.entity.OrderItem;
import com.freshin.backend.entity.OrderStatusHistory;
import com.freshin.backend.entity.Product;
import com.freshin.backend.entity.Role;
import com.freshin.backend.entity.Supplier;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.UserRole;
import com.freshin.backend.entity.UserRoleId;
import com.freshin.backend.entity.VendorListing;
import com.freshin.backend.repository.CategoryRepository;
import com.freshin.backend.repository.DeliveryPartnerRepository;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.OrderDeliveryRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.OrderStatusHistoryRepository;
import com.freshin.backend.repository.ProductRepository;
import com.freshin.backend.repository.RoleRepository;
import com.freshin.backend.repository.SupplierRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.UserRoleRepository;
import com.freshin.backend.repository.VendorListingRepository;
import com.freshin.backend.security.CustomUserDetails;
import com.freshin.backend.security.JwtService;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class OrderRetrievalBatchIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private OrderService orderService;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private OrderDeliveryRepository orderDeliveryRepository;
    @Autowired
    private OrderStatusHistoryRepository orderStatusHistoryRepository;
    @Autowired
    private DeliveryPartnerRepository deliveryPartnerRepository;
    @Autowired
    private MarketRepository marketRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private SupplierRepository supplierRepository;
    @Autowired
    private VendorListingRepository vendorListingRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRoleRepository userRoleRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private MockMvc mockMvc;
    private Market marketHyd;
    private Market marketBlr;
    private User customerOne;
    private User customerTwo;
    private User emptyCustomer;
    private User adminUser;
    private String customerOneJwt;
    private String emptyCustomerJwt;
    private String adminJwt;
    private Product mangoProduct;
    private Product spinachProduct;
    private VendorListing mangoListingHyd;
    private VendorListing spinachListingBlr;
    private DeliveryPartner partnerOne;
    private DeliveryPartner partnerTwo;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        Role customerRole = ensureRole("CUSTOMER");
        Role adminRole = ensureRole("ADMIN");

        marketHyd = createMarket("HYD-ORD", "Hyderabad Order Hub");
        marketBlr = createMarket("BLR-ORD", "Bengaluru Order Hub");

        customerOne = createUserWithRole("Asha Verma", "asha.ord@fresh.in", "9876511001", marketHyd, customerRole);
        customerTwo = createUserWithRole("Vikram Nair", "vikram.ord@fresh.in", "9876511002", marketBlr, customerRole);
        emptyCustomer = createUserWithRole("Meera Joshi", "meera.ord@fresh.in", "9876511003", marketHyd, customerRole);
        adminUser = createUserWithRole("Ops Admin", "opsadmin.ord@fresh.in", "9876511004", marketHyd, adminRole);

        customerOneJwt = issueJwt(customerOne, "CUSTOMER");
        emptyCustomerJwt = issueJwt(emptyCustomer, "CUSTOMER");
        adminJwt = issueJwt(adminUser, "ADMIN");

        Category produce = new Category();
        produce.setName("Batch Order Produce");
        produce.setEnabled(true);
        produce = categoryRepository.save(produce);

        mangoProduct = new Product();
        mangoProduct.setName("Kesar Mango");
        mangoProduct.setCategory(produce);
        mangoProduct.setActive(true);
        mangoProduct = productRepository.save(mangoProduct);

        spinachProduct = new Product();
        spinachProduct.setName("Baby Spinach");
        spinachProduct.setCategory(produce);
        spinachProduct.setActive(true);
        spinachProduct = productRepository.save(spinachProduct);

        Supplier supplier = new Supplier();
        supplier.setName("Deccan Farms");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        mangoListingHyd = createListing(mangoProduct, supplier, marketHyd, "150.00");
        spinachListingBlr = createListing(spinachProduct, supplier, marketBlr, "45.00");

        partnerOne = createPartner("Raju Rider", "9876522001", "Electric Van");
        partnerTwo = createPartner("Sita Courier", "9876522002", "Scooter");
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void customerOrderRetrievalHandlesEmptyAndMultipleOrdersWithConstantQueryCount() throws Exception {
        // Empty customer orders (no IN () query failure)
        authenticate(emptyCustomer, "CUSTOMER");
        assertThat(orderService.getMyOrders()).isEmpty();
        SecurityContextHolder.clearContext();

        mockMvc.perform(get("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + emptyCustomerJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // Create 4 orders for customerOne + 1 order for customerTwo (isolation check)
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        Order c1Oldest = createDetailedOrder(
                "ORD-C1-01", customerOne, marketHyd, mangoListingHyd, "DELIVERED",
                partnerOne, "DELIVERED", "Doorstep delivery completed", adminUser, base.plusHours(1));
        Order c1Second = createDetailedOrder(
                "ORD-C1-02", customerOne, marketHyd, spinachListingBlr, "OUT_FOR_DELIVERY",
                partnerTwo, "IN_TRANSIT", "Dispatched via partner", adminUser, base.plusHours(2));
        Order c1Third = createDetailedOrder(
                "ORD-C1-03", customerOne, marketHyd, mangoListingHyd, "CONFIRMED",
                partnerOne, "ASSIGNED", "Partner scheduled", adminUser, base.plusHours(3));
        Order c1Newest = createDetailedOrder(
                "ORD-C1-04", customerOne, marketHyd, spinachListingBlr, "PENDING",
                null, "UNASSIGNED", "Awaiting hub sorting", customerOne, base.plusHours(4));
        createDetailedOrder(
                "ORD-C2-01", customerTwo, marketBlr, spinachListingBlr, "CONFIRMED",
                partnerTwo, "ASSIGNED", "Other customer order", adminUser, base.plusHours(5));

        entityManager.flush();
        entityManager.clear();

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        authenticate(customerOne, "CUSTOMER");
        List<OrderResponseDTO> myOrders = orderService.getMyOrders();
        long statementCount = stats.getPrepareStatementCount();
        SecurityContextHolder.clearContext();

        // Expected bounded batch queries: 1 findByUserIdWithDetails + 1 deliveries + 1 status histories = 3
        assertThat(statementCount).isLessThanOrEqualTo(3L);

        assertThat(myOrders)
                .extracting(OrderResponseDTO::getOrderNumber)
                .containsExactly("ORD-C1-04", "ORD-C1-03", "ORD-C1-02", "ORD-C1-01");

        // Verify full hydrated customer, market, productId, delivery partner, and statusHistory details
        OrderResponseDTO oldestDto = myOrders.get(3);
        assertThat(oldestDto.getId()).isEqualTo(c1Oldest.getId());
        assertThat(oldestDto.getUserId()).isEqualTo(customerOne.getId());
        assertThat(oldestDto.getCustomerName()).isEqualTo("Asha Verma");
        assertThat(oldestDto.getCustomerMobile()).isEqualTo("9876511001");
        assertThat(oldestDto.getMarketCode()).isEqualTo("HYD-ORD");
        assertThat(oldestDto.getItems()).hasSize(1);
        assertThat(oldestDto.getItems().get(0).getProductId()).isEqualTo(mangoProduct.getId());
        assertThat(oldestDto.getItems().get(0).getVendorListingId()).isEqualTo(mangoListingHyd.getId());
        assertThat(oldestDto.getDelivery()).isNotNull();
        assertThat(oldestDto.getDelivery().getDeliveryPartnerId()).isEqualTo(partnerOne.getId());
        assertThat(oldestDto.getDelivery().getDeliveryPartnerName()).isEqualTo("Raju Rider");
        assertThat(oldestDto.getDelivery().getDeliveryPartnerPhone()).isEqualTo("9876522001");
        assertThat(oldestDto.getDelivery().getDeliveryPartnerVehicle()).isEqualTo("Electric Van");
        assertThat(oldestDto.getStatusHistory()).hasSize(2);
        assertThat(oldestDto.getStatusHistory().get(0).getNewStatus()).isEqualTo("PENDING");
        assertThat(oldestDto.getStatusHistory().get(0).getChangedByName()).isEqualTo("Asha Verma");
        assertThat(oldestDto.getStatusHistory().get(1).getNewStatus()).isEqualTo("DELIVERED");
        assertThat(oldestDto.getStatusHistory().get(1).getChangedByName()).isEqualTo("Ops Admin");

        // Second customer order with null partner still hydrates delivery status and distinct product ID
        assertThat(myOrders.get(0).getId()).isEqualTo(c1Newest.getId());
        assertThat(myOrders.get(0).getDelivery().getDeliveryPartnerId()).isNull();
        assertThat(myOrders.get(0).getItems().get(0).getProductId()).isEqualTo(spinachProduct.getId());
        assertThat(myOrders.get(1).getId()).isEqualTo(c1Third.getId());
        assertThat(myOrders.get(2).getId()).isEqualTo(c1Second.getId());

        // HTTP endpoint verification with real JWT
        mockMvc.perform(get("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerOneJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].orderNumber").value("ORD-C1-04"))
                .andExpect(jsonPath("$[3].delivery.deliveryPartnerName").value("Raju Rider"));
    }

    @Test
    void adminOrderRetrievalPreservesFilteringTieOrderAndUsesBoundedBatchQueries() throws Exception {
        // Empty result before orders exist (must not execute an empty IN () clause)
        assertThat(orderService.getAdminOrders("DELIVERED", null, "DOES-NOT-EXIST")).isEmpty();

        LocalDateTime base = LocalDateTime.of(2026, 12, 2, 12, 0);
        LocalDateTime tiedTimestamp = base.plusHours(3);

        Order o1Old = createDetailedOrder(
                "ORD-ADM-01", customerOne, marketHyd, mangoListingHyd, "PENDING",
                null, "UNASSIGNED", "Old order", customerOne, base.plusHours(1));
        Order o2TieFirst = createDetailedOrder(
                "ORD-ADM-02", customerOne, marketHyd, spinachListingBlr, "CONFIRMED",
                partnerOne, "ASSIGNED", "Tied timestamp first", adminUser, tiedTimestamp);
        Order o3TieSecond = createDetailedOrder(
                "ORD-ADM-03", customerTwo, marketBlr, spinachListingBlr, "CONFIRMED",
                partnerTwo, "IN_TRANSIT", "Tied timestamp second", adminUser, tiedTimestamp);
        Order o4TieThird = createDetailedOrder(
                "ORD-ADM-04", customerOne, marketBlr, mangoListingHyd, "CONFIRMED",
                partnerOne, "ASSIGNED", "Tied timestamp third", adminUser, tiedTimestamp);
        Order o5Newest = createDetailedOrder(
                "ORD-ADM-05", customerTwo, marketBlr, mangoListingHyd, "DELIVERED",
                partnerTwo, "DELIVERED", "Newest order", adminUser, base.plusHours(5));

        entityManager.flush();
        entityManager.clear();

        // Capture exact ordering returned by findAll(Sort.by(DESC, "createdAt")) so tie-order parity is proven
        List<Long> expectedOrderIds = orderRepository.findAll(Sort.by(Sort.Direction.DESC, "createdAt"))
                .stream()
                .map(Order::getId)
                .toList();

        entityManager.clear();

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        List<OrderResponseDTO> allAdminOrders = orderService.getAdminOrders(null, null, null);
        long statementCount = stats.getPrepareStatementCount();

        // Expected bounded batch queries:
        // 1 specification findAll + 1 findWithDetailsByIdInOrderByCreatedAtDesc + 1 deliveries + 1 status histories = 4
        assertThat(statementCount).isLessThanOrEqualTo(4L);

        assertThat(allAdminOrders).hasSize(5);
        assertThat(allAdminOrders)
                .extracting(OrderResponseDTO::getId)
                .containsExactlyElementsOf(expectedOrderIds);
        assertThat(allAdminOrders.get(0).getId()).isEqualTo(o5Newest.getId());
        assertThat(allAdminOrders.get(4).getId()).isEqualTo(o1Old.getId());

        // Check hydrated DTO fields on tied orders across different customers & partners
        OrderResponseDTO tieTwoDto = allAdminOrders.stream()
                .filter(dto -> dto.getId().equals(o3TieSecond.getId()))
                .findFirst()
                .orElseThrow();
        assertThat(tieTwoDto.getCustomerName()).isEqualTo("Vikram Nair");
        assertThat(tieTwoDto.getCustomerMobile()).isEqualTo("9876511002");
        assertThat(tieTwoDto.getMarketCode()).isEqualTo("BLR-ORD");
        assertThat(tieTwoDto.getItems().get(0).getProductId()).isEqualTo(spinachProduct.getId());
        assertThat(tieTwoDto.getDelivery().getDeliveryPartnerName()).isEqualTo("Sita Courier");
        assertThat(tieTwoDto.getStatusHistory()).hasSize(2);
        assertThat(tieTwoDto.getStatusHistory().get(1).getChangedByName()).isEqualTo("Ops Admin");

        assertThat(o2TieFirst.getId()).isNotNull();
        assertThat(o4TieThird.getId()).isNotNull();

        // Status, marketId, and search filtering
        List<OrderResponseDTO> confirmedBlr = orderService.getAdminOrders("confirmed", marketBlr.getId(), null);
        assertThat(confirmedBlr)
                .extracting(OrderResponseDTO::getOrderNumber)
                .containsExactlyInAnyOrder("ORD-ADM-03", "ORD-ADM-04");

        List<OrderResponseDTO> searchByCustomerMobile = orderService.getAdminOrders("ALL", null, "9876511002");
        assertThat(searchByCustomerMobile)
                .extracting(OrderResponseDTO::getOrderNumber)
                .containsExactly("ORD-ADM-05", "ORD-ADM-03");

        // HTTP filtering via ?q= alias and empty filter result
        mockMvc.perform(get("/api/admin/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt)
                        .param("status", "CONFIRMED")
                        .param("marketId", String.valueOf(marketBlr.getId()))
                        .param("q", "Vikram"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].orderNumber").value("ORD-ADM-03"));

        mockMvc.perform(get("/api/admin/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt)
                        .param("q", "NO-SUCH-ORDER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void orderEndpointsPreserveRoleAuthorization() throws Exception {
        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/orders"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerOneJwt))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
                .andExpect(status().isForbidden());
    }

    private Order createDetailedOrder(
            String orderNumber,
            User customer,
            Market market,
            VendorListing listing,
            String status,
            DeliveryPartner partner,
            String deliveryStatus,
            String deliveryNote,
            User statusActor,
            LocalDateTime createdAt) {
        Order order = new Order();
        order.setOrderNumber(orderNumber);
        order.setUser(customer);
        order.setMarket(market);
        order.setDeliveryFullName(customer.getFullName());
        order.setDeliveryMobileNumber(customer.getMobile());
        order.setDeliveryHouseNo("42");
        order.setDeliveryStreetArea("Green Park");
        order.setDeliveryCity(market.getCity());
        order.setDeliveryState(market.getState());
        order.setDeliveryPinCode("500009");
        order.setSubtotal(listing.getPrice());
        order.setDeliveryFee(BigDecimal.ZERO);
        order.setDiscountAmount(BigDecimal.ZERO);
        order.setTotalAmount(listing.getPrice());
        order.setStatus(status);
        order.setPaymentMethod("COD");
        order.setPaymentStatus("DELIVERED".equals(status) ? "PAID" : "COD_PENDING");

        OrderItem item = new OrderItem();
        item.setOrder(order);
        item.setVendorListing(listing);
        item.setProductName(listing.getProduct().getName());
        item.setSupplierName(listing.getSupplier().getName());
        item.setUnit(listing.getUnit());
        item.setQuantity(1);
        item.setUnitPrice(listing.getPrice());
        item.setSubtotal(listing.getPrice());
        order.getItems().add(item);

        Order savedOrder = orderRepository.save(order);

        OrderDelivery delivery = new OrderDelivery();
        delivery.setOrder(savedOrder);
        delivery.setDeliveryPartner(partner);
        delivery.setStatus(deliveryStatus);
        delivery.setDeliveryNotes(deliveryNote);
        orderDeliveryRepository.save(delivery);

        OrderStatusHistory placed = new OrderStatusHistory();
        placed.setOrder(savedOrder);
        placed.setPreviousStatus(null);
        placed.setNewStatus("PENDING");
        placed.setChangedBy(customer);
        placed.setDescription("Order placed");
        orderStatusHistoryRepository.save(placed);

        if (!"PENDING".equals(status)) {
            OrderStatusHistory updated = new OrderStatusHistory();
            updated.setOrder(savedOrder);
            updated.setPreviousStatus("PENDING");
            updated.setNewStatus(status);
            updated.setChangedBy(statusActor);
            updated.setDescription("Status updated to " + status);
            orderStatusHistoryRepository.save(updated);
        }

        entityManager.flush();
        entityManager.createNativeQuery("UPDATE orders SET created_at = :ts WHERE id = :id")
                .setParameter("ts", java.sql.Timestamp.valueOf(createdAt))
                .setParameter("id", savedOrder.getId())
                .executeUpdate();

        return savedOrder;
    }

    private Role ensureRole(String name) {
        return roleRepository.findByNameIgnoreCase(name)
                .orElseGet(() -> {
                    Role role = new Role();
                    role.setName(name);
                    return roleRepository.save(role);
                });
    }

    private Market createMarket(String code, String name) {
        Market market = new Market();
        market.setCode(code);
        market.setName(name);
        market.setLabel(name + ", India");
        market.setHubName(name + " Hub");
        market.setCity(name);
        market.setState("Telangana");
        market.setPincode("500009");
        market.setActive(true);
        return marketRepository.save(market);
    }

    private User createUserWithRole(String fullName, String email, String mobile, Market market, Role role) {
        User user = new User();
        user.setFullName(fullName);
        user.setEmail(email);
        user.setMobile(mobile);
        user.setPassword(passwordEncoder.encode("FreshPass12"));
        user.setPreferredMarket(market);
        user.setStatus("ACTIVE");
        user = userRepository.save(user);

        UserRole ur = new UserRole();
        ur.setId(new UserRoleId(user.getId(), role.getId()));
        ur.setUser(user);
        ur.setRole(role);
        userRoleRepository.save(ur);
        return user;
    }

    private VendorListing createListing(Product product, Supplier supplier, Market market, String price) {
        VendorListing listing = new VendorListing();
        listing.setProduct(product);
        listing.setSupplier(supplier);
        listing.setMarket(market);
        listing.setPrice(new BigDecimal(price));
        listing.setUnit("1 kg");
        listing.setStockQuantity(50);
        listing.setLowStockThreshold(5);
        listing.setAvailable(true);
        return vendorListingRepository.save(listing);
    }

    private DeliveryPartner createPartner(String name, String phone, String vehicleType) {
        DeliveryPartner partner = new DeliveryPartner();
        partner.setName(name);
        partner.setPhone(phone);
        partner.setVehicleType(vehicleType);
        partner.setStatus("AVAILABLE");
        return deliveryPartnerRepository.save(partner);
    }

    private String issueJwt(User user, String role) {
        CustomUserDetails details = new CustomUserDetails(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getMobile(),
                user.getPassword(),
                user.getStatus(),
                user.getTokenVersion() != null ? user.getTokenVersion() : 0,
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        return jwtService.generateToken(details);
    }

    private void authenticate(User user, String role) {
        CustomUserDetails details = new CustomUserDetails(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getMobile(),
                user.getPassword(),
                user.getStatus(),
                user.getTokenVersion() != null ? user.getTokenVersion() : 0,
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }
}
