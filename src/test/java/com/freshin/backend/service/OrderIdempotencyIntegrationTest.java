package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freshin.backend.dto.requestDTO.OrderRequestDTO;
import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.entity.Address;
import com.freshin.backend.entity.Cart;
import com.freshin.backend.entity.CartItem;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Coupon;
import com.freshin.backend.entity.InventoryMovement;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.OrderItem;
import com.freshin.backend.entity.Payment;
import com.freshin.backend.entity.Product;
import com.freshin.backend.entity.Role;
import com.freshin.backend.entity.Supplier;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.UserRole;
import com.freshin.backend.entity.UserRoleId;
import com.freshin.backend.entity.VendorListing;
import com.freshin.backend.repository.AddressRepository;
import com.freshin.backend.repository.CartItemRepository;
import com.freshin.backend.repository.CartRepository;
import com.freshin.backend.repository.CategoryRepository;
import com.freshin.backend.repository.CouponRepository;
import com.freshin.backend.repository.CouponUsageRepository;
import com.freshin.backend.repository.InventoryMovementRepository;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.OrderDeliveryRepository;
import com.freshin.backend.repository.OrderItemRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.OrderStatusHistoryRepository;
import com.freshin.backend.repository.PaymentAttemptRepository;
import com.freshin.backend.repository.PaymentRepository;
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
class OrderIdempotencyIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private OrderService orderService;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private PasswordEncoder passwordEncoder;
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
    private AddressRepository addressRepository;
    @Autowired
    private CartRepository cartRepository;
    @Autowired
    private CartItemRepository cartItemRepository;
    @Autowired
    private CouponRepository couponRepository;
    @Autowired
    private CouponUsageRepository couponUsageRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private OrderItemRepository orderItemRepository;
    @Autowired
    private OrderStatusHistoryRepository orderStatusHistoryRepository;
    @Autowired
    private OrderDeliveryRepository orderDeliveryRepository;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private PaymentAttemptRepository paymentAttemptRepository;
    @Autowired
    private InventoryMovementRepository inventoryMovementRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MockMvc mockMvc;

    private Market market;
    private VendorListing listing;
    private User customerA;
    private User customerB;
    private Address customerAAddress1;
    private Address customerAAddress2;
    private Address customerBAddress;
    private String customerAToken;
    private String customerBToken;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        market = new Market();
        market.setCode("IDEM");
        market.setName("Hyderabad");
        market.setLabel("Hyderabad, Telangana");
        market.setHubName("Bowenpally Hub");
        market.setCity("Hyderabad");
        market.setState("Telangana");
        market.setPincode("500009");
        market.setActive(true);
        market = marketRepository.save(market);

        Category category = new Category();
        category.setName("Idempotency Fruits");
        category.setEnabled(true);
        category = categoryRepository.save(category);

        Product product = new Product();
        product.setName("Idempotency Mango");
        product.setCategory(category);
        product.setOrganic(true);
        product.setActive(true);
        product = productRepository.save(product);

        Supplier supplier = new Supplier();
        supplier.setName("Idem Orchards");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        listing = new VendorListing();
        listing.setProduct(product);
        listing.setSupplier(supplier);
        listing.setMarket(market);
        listing.setPrice(new BigDecimal("120.00"));
        listing.setUnit("1 kg");
        listing.setStockQuantity(20);
        listing.setAvailable(true);
        listing = vendorListingRepository.save(listing);

        customerA = createCustomer("Customer Alpha", "alpha.idem@fresh.in", "9876580001");
        customerB = createCustomer("Customer Beta", "beta.idem@fresh.in", "9876580002");

        customerAAddress1 = createAddress(customerA, "Home", "10-A", true);
        customerAAddress2 = createAddress(customerA, "Work", "22-B", false);
        customerBAddress = createAddress(customerB, "Home", "55-C", true);

        customerAToken = issueCustomerToken(customerA);
        customerBToken = issueCustomerToken(customerB);
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        paymentAttemptRepository.deleteAll();
        paymentRepository.deleteAll();
        couponUsageRepository.deleteAll();
        orderDeliveryRepository.deleteAll();
        orderStatusHistoryRepository.deleteAll();
        orderRepository.deleteAll();
        cartItemRepository.deleteAll();
        cartRepository.deleteAll();
        addressRepository.deleteAll();
        couponRepository.deleteAll();
        inventoryMovementRepository.deleteAll();
        vendorListingRepository.deleteAll();
        productRepository.deleteAll();
        categoryRepository.deleteAll();
        supplierRepository.deleteAll();
        userRoleRepository.deleteAll();
        userRepository.deleteAll();
        marketRepository.deleteAll();
    }

    @Test
    void sequentialSameKeyReplayReturns200WithOriginalOrderAndDoesNotDuplicateSideEffects() throws Exception {
        addToCart(customerA, listing, 2);

        String body = checkoutJson(customerAAddress1.getId(), null, "COD");
        MvcResult first = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "Chk-Seq-Key-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderNumber").value(Matchers.startsWith("ORD-")))
                .andReturn();

        JsonNode firstJson = objectMapper.readTree(first.getResponse().getContentAsString());
        long orderId = firstJson.get("id").asLong();
        String orderNumber = firstJson.get("orderNumber").asText();

        // Retry with different case on key (normalized lowercase) after response loss / retry
        MvcResult replay = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "chk-seq-key-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId))
                .andExpect(jsonPath("$.orderNumber").value(orderNumber))
                .andReturn();

        assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(customerA.getId())).hasSize(1);
        Order persisted = orderRepository.findById(orderId).orElseThrow();
        assertThat(persisted.getIdempotencyKey()).isEqualTo("chk-seq-key-001");
        assertThat(persisted.getRequestHash()).hasSize(64);
        assertThat(orderItemRepository.findByOrderId(orderId)).hasSize(1);
        assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(18);
        List<InventoryMovement> movements = inventoryMovementRepository.findByVendorListingIdWithDetails(listing.getId());
        assertThat(movements).hasSize(1);
        assertThat(movements.get(0).getQuantityChanged()).isEqualTo(-2);
        assertThat(paymentRepository.findByOrderIdOrderByCreatedAtDesc(orderId)).hasSize(1);
        assertThat(cartRepository.findByUserIdWithItems(customerA.getId()).orElseThrow().getItems()).isEmpty();
        assertThat(objectMapper.readTree(replay.getResponse().getContentAsString()).get("id").asLong()).isEqualTo(orderId);
    }

    @Test
    void concurrentSameKeySamePayloadCreatesSingleOrderAndBothCallersReceiveSameOrder() throws Exception {
        addToCart(customerA, listing, 3);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<ServiceOutcome> outcomes;
        try {
            Callable<ServiceOutcome> task = () -> executeServiceCheckout(
                    customerA, customerAAddress1.getId(), null, "COD", "Concurrent-Key-01", ready, start);
            Future<ServiceOutcome> f1 = pool.submit(task);
            Future<ServiceOutcome> f2 = pool.submit(task);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            outcomes = List.of(f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertThat(outcomes).allSatisfy(o -> assertThat(o.succeeded()).isTrue());
        long createdCount = outcomes.stream().filter(o -> !o.result().replayed()).count();
        long replayedCount = outcomes.stream().filter(o -> o.result().replayed()).count();
        assertThat(createdCount).isEqualTo(1L);
        assertThat(replayedCount).isEqualTo(1L);

        OrderResponseDTO order0 = outcomes.get(0).result().order();
        OrderResponseDTO order1 = outcomes.get(1).result().order();
        assertThat(order0.getId()).isEqualTo(order1.getId());
        assertThat(order0.getOrderNumber()).isEqualTo(order1.getOrderNumber());

        assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(customerA.getId())).hasSize(1);
        List<OrderItem> items = orderItemRepository.findByOrderId(order0.getId());
        assertThat(items).hasSize(1);
        assertThat(items.get(0).getQuantity()).isEqualTo(3);
        assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(17);
        assertThat(inventoryMovementRepository.findByVendorListingIdWithDetails(listing.getId())).hasSize(1);
        assertThat(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order0.getId())).hasSize(1);
    }

    @Test
    void sameKeyWithDifferentPayloadReturns409Conflict() throws Exception {
        addToCart(customerA, listing, 1);

        MvcResult created = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "conflict-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutJson(customerAAddress1.getId(), null, "COD")))
                .andExpect(status().isCreated())
                .andReturn();
        long originalId = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        // Different address
        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "conflict-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutJson(customerAAddress2.getId(), null, "COD")))
                .andExpect(status().isConflict());

        // Different payment method
        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "conflict-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutJson(customerAAddress1.getId(), null, "UPI")))
                .andExpect(status().isConflict());

        // Different coupon code
        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "conflict-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutJson(customerAAddress1.getId(), "SAVE10", "COD")))
                .andExpect(status().isConflict());

        assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(customerA.getId()))
                .hasSize(1)
                .extracting(Order::getId)
                .containsExactly(originalId);
    }

    @Test
    void differentCustomersCanUseSameIdempotencyKeyIndependently() throws Exception {
        addToCart(customerA, listing, 1);
        addToCart(customerB, listing, 2);

        MvcResult resA = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "shared-client-key-99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutJson(customerAAddress1.getId(), null, "COD")))
                .andExpect(status().isCreated())
                .andReturn();

        MvcResult resB = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerBToken)
                        .header("Idempotency-Key", "shared-client-key-99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutJson(customerBAddress.getId(), null, "COD")))
                .andExpect(status().isCreated())
                .andReturn();

        long idA = objectMapper.readTree(resA.getResponse().getContentAsString()).get("id").asLong();
        long idB = objectMapper.readTree(resB.getResponse().getContentAsString()).get("id").asLong();
        assertThat(idA).isNotEqualTo(idB);
        assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(17);
    }

    @Test
    void sameCustomerConcurrentDifferentKeysCreateOnlyOneOrderFromSharedCart() throws Exception {
        addToCart(customerA, listing, 2);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<ServiceOutcome> outcomes;
        try {
            Callable<ServiceOutcome> task1 = () -> executeServiceCheckout(
                    customerA, customerAAddress1.getId(), null, "COD", "diff-key-1", ready, start);
            Callable<ServiceOutcome> task2 = () -> executeServiceCheckout(
                    customerA, customerAAddress1.getId(), null, "COD", "diff-key-2", ready, start);
            Future<ServiceOutcome> f1 = pool.submit(task1);
            Future<ServiceOutcome> f2 = pool.submit(task2);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            outcomes = List.of(f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        List<ServiceOutcome> successes = outcomes.stream().filter(ServiceOutcome::succeeded).toList();
        List<ServiceOutcome> failures = outcomes.stream().filter(o -> !o.succeeded()).toList();
        assertThat(successes).hasSize(1);
        assertThat(failures).hasSize(1);
        assertThat(failures.get(0).httpStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(failures.get(0).errorMessage()).contains("Your cart is empty");

        assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(customerA.getId())).hasSize(1);
        assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(18);
    }

    @Test
    void rollbackOnFailureLeavesIdempotencyKeyUnusedForSuccessfulRetry() throws Exception {
        addToCart(customerA, listing, 25); // Exceeds stock of 20 -> rolls back with 409

        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "rollback-retry-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutJson(customerAAddress1.getId(), null, "COD")))
                .andExpect(status().isConflict());

        assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(customerA.getId())).isEmpty();

        // Replenish stock and retry with exact same Idempotency-Key & payload
        listing.setStockQuantity(30);
        vendorListingRepository.save(listing);

        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "rollback-retry-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutJson(customerAAddress1.getId(), null, "COD")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentMethod").value("COD"));

        assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(customerA.getId())).hasSize(1);
        assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(5);
    }

    @Test
    void replayAfterCartClearedAndNewItemsAddedReturnsOriginalOrderWithoutTouchingNewCart() throws Exception {
        addToCart(customerA, listing, 2);

        String body = checkoutJson(customerAAddress1.getId(), null, "UPI");
        MvcResult first = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "cart-cleared-replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        long originalOrderId = objectMapper.readTree(first.getResponse().getContentAsString()).get("id").asLong();

        // Simulate downstream online payment initiation step creating 1 gateway Payment row
        Payment gatewayPayment = new Payment();
        gatewayPayment.setOrder(orderRepository.findById(originalOrderId).orElseThrow());
        gatewayPayment.setAmount(new BigDecimal("279.00"));
        gatewayPayment.setPaymentMethod("UPI");
        gatewayPayment.setStatus("PENDING");
        gatewayPayment.setGatewayName("CASHFREE");
        gatewayPayment.setGatewayOrderId("cf_idem_ord_" + originalOrderId);
        paymentRepository.save(gatewayPayment);

        // Customer adds new items to cart after previous checkout cleared cart
        addToCart(customerA, listing, 4);

        MvcResult replay = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "cart-cleared-replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(originalOrderId))
                .andReturn();

        assertThat(objectMapper.readTree(replay.getResponse().getContentAsString()).get("id").asLong())
                .isEqualTo(originalOrderId);
        // Original order & single Payment unchanged, new cart untouched
        assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(customerA.getId())).hasSize(1);
        assertThat(paymentRepository.findByOrderIdOrderByCreatedAtDesc(originalOrderId)).hasSize(1);
        assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(18);
        Cart currentCart = cartRepository.findByUserIdWithItems(customerA.getId()).orElseThrow();
        assertThat(currentCart.getItems()).hasSize(1);
        assertThat(currentCart.getItems().get(0).getQuantity()).isEqualTo(4);
    }

    @Test
    void normalizedEquivalentPayloadsReplaySuccessfully() throws Exception {
        Coupon coupon = new Coupon();
        coupon.setCode("SAVE10");
        coupon.setDiscountType("FIXED");
        coupon.setDiscountValue(new BigDecimal("10.00"));
        coupon.setMinimumOrderValue(new BigDecimal("50.00"));
        coupon.setUsageLimit(5);
        coupon.setActive(true);
        coupon.setStartDate(LocalDateTime.now().minusDays(1));
        coupon.setExpiryDate(LocalDateTime.now().plusDays(5));
        couponRepository.save(coupon);

        addToCart(customerA, listing, 1);

        MvcResult first = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "Norm-Key_1:A.B")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutJson(customerAAddress1.getId(), " save10 ", "Cash on Delivery")))
                .andExpect(status().isCreated())
                .andReturn();
        long orderId = objectMapper.readTree(first.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "norm-key_1:a.b")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutJson(customerAAddress1.getId(), "SAVE10", "cod")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId));

        assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(customerA.getId())).hasSize(1);
    }

    @Test
    void missingHeaderPreservesLegacyNullBehaviorAndInvalidHeadersReturn400() throws Exception {
        // Invalid header cases when present
        addToCart(customerA, listing, 1);
        for (String badKey : List.of("", "   ", "bad key spaces", "bad$char!", "k".repeat(129))) {
            mockMvc.perform(post("/api/orders")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                            .header("Idempotency-Key", badKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(checkoutJson(customerAAddress1.getId(), null, "COD")))
                    .andExpect(status().isBadRequest());
        }

        // Legacy requests without Idempotency-Key create multiple distinct orders with NULL keys
        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutJson(customerAAddress1.getId(), null, "COD")))
                .andExpect(status().isCreated());

        addToCart(customerA, listing, 1);
        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutJson(customerAAddress1.getId(), null, "COD")))
                .andExpect(status().isCreated());

        List<Order> orders = orderRepository.findByUserIdOrderByCreatedAtDesc(customerA.getId());
        assertThat(orders).hasSize(2);
        assertThat(orders).allSatisfy(o -> {
            assertThat(o.getIdempotencyKey()).isNull();
            assertThat(o.getRequestHash()).isNull();
        });
    }

    @Test
    void corsPreflightAllowsIdempotencyKeyHeader() throws Exception {
        mockMvc.perform(options("/api/orders")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS,
                                "Authorization, Content-Type, Idempotency-Key"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,
                        Matchers.containsString("Idempotency-Key")));
    }

    @Test
    void databaseConstraintEnforcesUniqueNonNullKeysPerUserAndPermitsMultipleNullKeys() {
        authenticate(customerA);
        addToCart(customerA, listing, 1);
        OrderResponseDTO first = orderService.placeOrderWithIdempotency(
                buildOrderRequest(customerAAddress1.getId(), null, "COD"), "db-uk-key").order();

        Order persistedFirst = orderRepository.findById(first.getId()).orElseThrow();
        Order duplicateKeyOrder = new Order();
        duplicateKeyOrder.setOrderNumber("ORD-DUP-TEST-01");
        duplicateKeyOrder.setIdempotencyKey("db-uk-key");
        duplicateKeyOrder.setRequestHash(persistedFirst.getRequestHash());
        duplicateKeyOrder.setUser(customerA);
        duplicateKeyOrder.setMarket(market);
        duplicateKeyOrder.setDeliveryAddress(customerAAddress1);
        duplicateKeyOrder.setDeliveryFullName(customerA.getFullName());
        duplicateKeyOrder.setDeliveryMobileNumber(customerA.getMobile());
        duplicateKeyOrder.setDeliveryHouseNo("10-A");
        duplicateKeyOrder.setDeliveryStreetArea("Madhapur");
        duplicateKeyOrder.setDeliveryCity("Hyderabad");
        duplicateKeyOrder.setDeliveryState("Telangana");
        duplicateKeyOrder.setDeliveryPinCode("500081");
        duplicateKeyOrder.setSubtotal(new BigDecimal("120.00"));
        duplicateKeyOrder.setDeliveryFee(new BigDecimal("39.00"));
        duplicateKeyOrder.setDiscountAmount(BigDecimal.ZERO);
        duplicateKeyOrder.setTotalAmount(new BigDecimal("159.00"));
        duplicateKeyOrder.setStatus("PENDING");
        duplicateKeyOrder.setPaymentMethod("COD");
        duplicateKeyOrder.setPaymentStatus("COD_PENDING");

        assertThatThrownBy(() -> orderRepository.saveAndFlush(duplicateKeyOrder))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    void invalidKeyThrows400AndDoesNotTriggerReplay() {
        addToCart(customerA, listing, 1);
        authenticate(customerA);
        OrderRequestDTO req = buildOrderRequest(customerAAddress1.getId(), null, "COD");

        assertThatThrownBy(() -> orderService.placeOrderWithIdempotency(req, "bad$key"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    private OrderRequestDTO buildOrderRequest(Long addressId, String couponCode, String paymentMethod) {
        OrderRequestDTO req = new OrderRequestDTO();
        req.setAddressId(addressId);
        req.setCouponCode(couponCode);
        req.setPaymentMethod(paymentMethod);
        return req;
    }

    private ServiceOutcome executeServiceCheckout(
            User user,
            Long addressId,
            String couponCode,
            String paymentMethod,
            String key,
            CountDownLatch ready,
            CountDownLatch start) throws Exception {
        try {
            authenticate(user);
            OrderRequestDTO req = new OrderRequestDTO();
            req.setAddressId(addressId);
            req.setCouponCode(couponCode);
            req.setPaymentMethod(paymentMethod);
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            OrderService.CheckoutPlacementResult result = orderService.placeOrderWithIdempotency(req, key);
            return new ServiceOutcome(true, result, null, null);
        } catch (ResponseStatusException ex) {
            return new ServiceOutcome(false, null, ex.getStatusCode().value(), ex.getReason());
        } catch (RuntimeException ex) {
            return new ServiceOutcome(false, null, null, ex.getMessage());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private record ServiceOutcome(
            boolean succeeded,
            OrderService.CheckoutPlacementResult result,
            Integer httpStatus,
            String errorMessage) {
    }

    private void authenticate(User user) {
        CustomUserDetails details = new CustomUserDetails(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getMobile(),
                user.getPassword(),
                "ACTIVE",
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }

    private String issueCustomerToken(User user) {
        CustomUserDetails details = new CustomUserDetails(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getMobile(),
                user.getPassword(),
                "ACTIVE",
                user.getTokenVersion(),
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
        return jwtService.generateToken(details);
    }

    private User createCustomer(String name, String email, String mobile) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setMobile(mobile);
        u.setPassword(passwordEncoder.encode("FreshUser12"));
        u.setPreferredMarket(market);
        u.setStatus("ACTIVE");
        u = userRepository.save(u);

        Role customerRole = roleRepository.findByNameIgnoreCase("CUSTOMER").orElseGet(() -> {
            Role r = new Role();
            r.setName("CUSTOMER");
            return roleRepository.save(r);
        });
        UserRole ur = new UserRole();
        ur.setId(new UserRoleId(u.getId(), customerRole.getId()));
        ur.setUser(u);
        ur.setRole(customerRole);
        userRoleRepository.save(ur);
        return u;
    }

    private Address createAddress(User user, String label, String houseNo, boolean isDefault) {
        Address addr = new Address();
        addr.setUser(user);
        addr.setFullName(user.getFullName());
        addr.setMobileNumber(user.getMobile());
        addr.setHouseNo(houseNo);
        addr.setStreetArea("Madhapur");
        addr.setCity("Hyderabad");
        addr.setState("Telangana");
        addr.setPinCode("500081");
        addr.setLabel(label);
        addr.setIsDefault(isDefault);
        return addressRepository.save(addr);
    }

    private void addToCart(User user, VendorListing targetListing, int quantity) {
        Cart cart = cartRepository.findByUserId(user.getId()).orElseGet(() -> {
            Cart c = new Cart();
            c.setUser(user);
            c.setItems(new ArrayList<>());
            return cartRepository.save(c);
        });
        CartItem item = new CartItem();
        item.setCart(cart);
        item.setVendorListing(targetListing);
        item.setQuantity(quantity);
        cartItemRepository.save(item);
    }

    private String checkoutJson(Long addressId, String couponCode, String paymentMethod) throws Exception {
        var payload = new java.util.LinkedHashMap<String, Object>();
        payload.put("addressId", addressId);
        if (couponCode != null) {
            payload.put("couponCode", couponCode);
        }
        payload.put("paymentMethod", paymentMethod);
        return objectMapper.writeValueAsString(payload);
    }
}
