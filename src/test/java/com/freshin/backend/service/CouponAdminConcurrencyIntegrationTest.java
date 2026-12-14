package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import java.util.concurrent.atomic.AtomicReference;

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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.CouponRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderRequestDTO;
import com.freshin.backend.dto.responseDTO.CouponResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.entity.Address;
import com.freshin.backend.entity.Cart;
import com.freshin.backend.entity.CartItem;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Coupon;
import com.freshin.backend.entity.Market;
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
class CouponAdminConcurrencyIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private CouponService couponService;
    @Autowired
    private OrderService orderService;
    @Autowired
    private CouponRepository couponRepository;
    @Autowired
    private CouponUsageRepository couponUsageRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private OrderStatusHistoryRepository orderStatusHistoryRepository;
    @Autowired
    private OrderDeliveryRepository orderDeliveryRepository;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private PaymentAttemptRepository paymentAttemptRepository;
    @Autowired
    private CartRepository cartRepository;
    @Autowired
    private CartItemRepository cartItemRepository;
    @Autowired
    private AddressRepository addressRepository;
    @Autowired
    private InventoryMovementRepository inventoryMovementRepository;
    @Autowired
    private VendorListingRepository vendorListingRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private SupplierRepository supplierRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRoleRepository userRoleRepository;
    @Autowired
    private MarketRepository marketRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private TransactionTemplate baseTransactionTemplate;

    private MockMvc mockMvc;
    private TransactionTemplate writeTxTemplate;
    private Market market;
    private VendorListing listing;
    private User admin;
    private User customer;
    private Address customerAddress;
    private String adminToken;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        writeTxTemplate = new TransactionTemplate(baseTransactionTemplate.getTransactionManager());
        writeTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        writeTxTemplate.setReadOnly(false);

        market = new Market();
        market.setCode("CPNC");
        market.setName("Hyderabad");
        market.setLabel("Hyderabad, Telangana");
        market.setHubName("Bowenpally Hub");
        market.setCity("Hyderabad");
        market.setState("Telangana");
        market.setPincode("500009");
        market.setActive(true);
        market = marketRepository.save(market);

        Category category = new Category();
        category.setName("Coupon Concurrency Fruits");
        category.setEnabled(true);
        category = categoryRepository.save(category);

        Product product = new Product();
        product.setName("Concurrency Mango");
        product.setCategory(category);
        product.setOrganic(true);
        product.setActive(true);
        product = productRepository.save(product);

        Supplier supplier = new Supplier();
        supplier.setName("Coupon Farms");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        listing = new VendorListing();
        listing.setProduct(product);
        listing.setSupplier(supplier);
        listing.setMarket(market);
        listing.setPrice(new BigDecimal("200.00"));
        listing.setUnit("1 kg");
        listing.setStockQuantity(30);
        listing.setAvailable(true);
        listing = vendorListingRepository.save(listing);

        admin = createUser("Coupon Admin", "coupon.admin@fresh.in", "9876511001", "ADMIN");
        customer = createUser("Coupon Customer", "coupon.cust@fresh.in", "9876511002", "CUSTOMER");
        customerAddress = createDefaultAddress(customer);
        adminToken = issueToken(admin, "ADMIN");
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
    void updateNonexistentCouponReturns404() throws Exception {
        mockMvc.perform(put("/api/admin/coupons/999999")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "MISSING10",
                                  "discountType": "FIXED",
                                  "discountValue": 10.00,
                                  "minimumOrderValue": 50.00,
                                  "usageLimit": 10,
                                  "expiryDate": "2030-01-01T00:00:00"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Coupon not found"));
    }

    @Test
    void updateCouponWithExistingUsagePreservesUsedCountAndUpdatesMetadata() {
        CouponResponseDTO created = couponService.createCoupon(
                buildCouponRequest("USEDKEEP", "FIXED", new BigDecimal("20.00"), 10, true, "Initial"));
        addToCart(customer, listing, 2);
        authenticate(customer, "CUSTOMER");
        OrderRequestDTO orderReq = new OrderRequestDTO();
        orderReq.setAddressId(customerAddress.getId());
        orderReq.setCouponCode("USEDKEEP");
        orderReq.setPaymentMethod("COD");
        orderService.placeOrder(orderReq);
        SecurityContextHolder.clearContext();

        CouponResponseDTO updated = couponService.updateCoupon(
                created.getId(),
                buildCouponRequest("USEDKEEP", "FIXED", new BigDecimal("25.00"), 15, true, "Updated Desc"));

        assertThat(updated.getUsedCount()).isEqualTo(1);
        assertThat(updated.getDiscountValue()).isEqualByComparingTo("25.00");
        assertThat(updated.getDescription()).isEqualTo("Updated Desc");

        Coupon persisted = couponRepository.findById(created.getId()).orElseThrow();
        assertThat(persisted.getUsedCount()).isEqualTo(1);
        assertThat(couponUsageRepository.countByCouponIdAndUserId(created.getId(), customer.getId())).isEqualTo(1L);
    }

    @Test
    void deleteNonexistentCouponReturns404() throws Exception {
        mockMvc.perform(delete("/api/admin/coupons/999999")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Coupon not found"));
    }

    @Test
    void deleteCouponWithExistingUsageReturns409WithIntendedMessage() throws Exception {
        CouponResponseDTO created = couponService.createCoupon(
                buildCouponRequest("USEDNDEL", "FIXED", new BigDecimal("15.00"), 5, true, "In use"));
        addToCart(customer, listing, 1);
        authenticate(customer, "CUSTOMER");
        OrderRequestDTO orderReq = new OrderRequestDTO();
        orderReq.setAddressId(customerAddress.getId());
        orderReq.setCouponCode("USEDNDEL");
        orderReq.setPaymentMethod("COD");
        orderService.placeOrder(orderReq);
        SecurityContextHolder.clearContext();

        mockMvc.perform(delete("/api/admin/coupons/" + created.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Cannot delete coupon with redemption history; deactivate it instead"));

        assertThat(couponRepository.findById(created.getId())).isPresent();
    }

    @Test
    void concurrentCheckoutCommitsFirstAndAdminUpdateWaitsAndPreservesIncrement() throws Exception {
        CouponResponseDTO created = couponService.createCoupon(
                buildCouponRequest("K1CHKFIRST", "FIXED", new BigDecimal("20.00"), 10, true, "Original"));
        addToCart(customer, listing, 2);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch checkoutLockedCoupon = new CountDownLatch(1);
            CountDownLatch adminStarted = new CountDownLatch(1);
            CountDownLatch releaseCheckoutLock = new CountDownLatch(1);
            AtomicReference<Thread> adminThreadRef = new AtomicReference<>();

            Future<OrderResponseDTO> checkoutFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(customer, "CUSTOMER");
                try {
                    OrderRequestDTO req = new OrderRequestDTO();
                    req.setAddressId(customerAddress.getId());
                    req.setCouponCode("K1CHKFIRST");
                    req.setPaymentMethod("COD");
                    OrderResponseDTO order = orderService.placeOrder(req);
                    checkoutLockedCoupon.countDown();
                    assertThat(releaseCheckoutLock.await(10, TimeUnit.SECONDS)).isTrue();
                    return order;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(checkoutLockedCoupon.await(5, TimeUnit.SECONDS)).isTrue();

            Future<CouponResponseDTO> adminFuture = pool.submit(() -> {
                adminThreadRef.set(Thread.currentThread());
                adminStarted.countDown();
                return couponService.updateCoupon(
                        created.getId(),
                        buildCouponRequest("K1CHKFIRST", "FIXED", new BigDecimal("35.00"), 12, true, "Admin Updated"));
            });

            assertThat(adminStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(adminThreadRef.get(), 1000);
            // Admin update must remain blocked while checkout holds the coupon lock
            assertThat(adminFuture.isDone()).isFalse();
            releaseCheckoutLock.countDown();

            OrderResponseDTO order = checkoutFuture.get(15, TimeUnit.SECONDS);
            CouponResponseDTO updated = adminFuture.get(15, TimeUnit.SECONDS);

            assertThat(order.getDiscountAmount()).isEqualByComparingTo("20.00");
            assertThat(updated.getUsedCount()).isEqualTo(1);
            assertThat(updated.getDescription()).isEqualTo("Admin Updated");

            Coupon persisted = couponRepository.findById(created.getId()).orElseThrow();
            assertThat(persisted.getUsedCount()).isEqualTo(1);
            assertThat(persisted.getDiscountValue()).isEqualByComparingTo("35.00");
            assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(customer.getId())).hasSize(1);
            assertThat(couponUsageRepository.countByCouponIdAndUserId(created.getId(), customer.getId())).isEqualTo(1L);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentAdminUpdateLocksFirstAndCheckoutObservesUpdatedCouponRules() throws Exception {
        CouponResponseDTO created = couponService.createCoupon(
                buildCouponRequest("K1ADMFIRST", "FIXED", new BigDecimal("10.00"), 10, true, "Before"));
        addToCart(customer, listing, 2); // 2 * 200 = 400

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch adminHoldsLock = new CountDownLatch(1);
            CountDownLatch checkoutStarted = new CountDownLatch(1);
            CountDownLatch releaseAdminLock = new CountDownLatch(1);
            AtomicReference<Thread> checkoutThreadRef = new AtomicReference<>();

            Future<CouponResponseDTO> adminFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                CouponResponseDTO updated = couponService.updateCoupon(
                        created.getId(),
                        buildCouponRequest("K1ADMFIRST", "FIXED", new BigDecimal("50.00"), 10, true, "Updated First"));
                adminHoldsLock.countDown();
                try {
                    assertThat(releaseAdminLock.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
                return updated;
            }));

            assertThat(adminHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<OrderResponseDTO> checkoutFuture = pool.submit(() -> {
                checkoutThreadRef.set(Thread.currentThread());
                authenticate(customer, "CUSTOMER");
                try {
                    OrderRequestDTO req = new OrderRequestDTO();
                    req.setAddressId(customerAddress.getId());
                    req.setCouponCode("K1ADMFIRST");
                    req.setPaymentMethod("COD");
                    checkoutStarted.countDown();
                    return orderService.placeOrder(req);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(checkoutStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(checkoutThreadRef.get(), 1000);
            assertThat(checkoutFuture.isDone()).isFalse();
            releaseAdminLock.countDown();

            adminFuture.get(15, TimeUnit.SECONDS);
            OrderResponseDTO order = checkoutFuture.get(15, TimeUnit.SECONDS);

            assertThat(order.getDiscountAmount()).isEqualByComparingTo("50.00");
            assertThat(couponRepository.findById(created.getId()).orElseThrow().getUsedCount()).isEqualTo(1);
            assertThat(couponUsageRepository.countByCouponIdAndUserId(created.getId(), customer.getId())).isEqualTo(1L);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void previouslyManagedStaleCouponEntityIsRefreshedBeforeUpdate() throws Exception {
        CouponResponseDTO created = couponService.createCoupon(
                buildCouponRequest("K1L1STALE", "FIXED", new BigDecimal("20.00"), 10, true, "Before Stale"));
        addToCart(customer, listing, 2);

        ExecutorService pool = Executors.newFixedThreadPool(1);
        try {
            CountDownLatch adminLoadedStale = new CountDownLatch(1);
            CountDownLatch checkoutCommitted = new CountDownLatch(1);

            Future<Void> checkoutTask = pool.submit(() -> {
                assertThat(adminLoadedStale.await(5, TimeUnit.SECONDS)).isTrue();
                authenticate(customer, "CUSTOMER");
                try {
                    OrderRequestDTO req = new OrderRequestDTO();
                    req.setAddressId(customerAddress.getId());
                    req.setCouponCode("K1L1STALE");
                    req.setPaymentMethod("COD");
                    orderService.placeOrder(req);
                } finally {
                    SecurityContextHolder.clearContext();
                    checkoutCommitted.countDown();
                }
                return null;
            });

            CouponResponseDTO updated = writeTxTemplate.execute(status -> {
                // Pre-load Coupon into admin's L1 persistence context with stale usedCount = 0
                Coupon stale = couponRepository.findById(created.getId()).orElseThrow();
                assertThat(stale.getUsedCount()).isZero();
                adminLoadedStale.countDown();
                try {
                    assertThat(checkoutCommitted.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
                return couponService.updateCoupon(
                        created.getId(),
                        buildCouponRequest("K1L1STALE", "FIXED", new BigDecimal("30.00"), 10, true, "After Stale"));
            });

            checkoutTask.get(15, TimeUnit.SECONDS);
            assertThat(updated.getUsedCount()).isEqualTo(1);
            Coupon persisted = couponRepository.findById(created.getId()).orElseThrow();
            assertThat(persisted.getUsedCount()).isEqualTo(1);
            assertThat(persisted.getDescription()).isEqualTo("After Stale");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentCheckoutCommitsFirstAndAdminDeleteReturnsIntended409() throws Exception {
        CouponResponseDTO created = couponService.createCoupon(
                buildCouponRequest("K4CHKFIRST", "FIXED", new BigDecimal("20.00"), 10, true, "K4"));
        addToCart(customer, listing, 2);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch checkoutHoldsLock = new CountDownLatch(1);
            CountDownLatch deleteStarted = new CountDownLatch(1);
            CountDownLatch releaseCheckoutLock = new CountDownLatch(1);
            AtomicReference<Thread> deleteThreadRef = new AtomicReference<>();

            Future<OrderResponseDTO> checkoutFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(customer, "CUSTOMER");
                try {
                    OrderRequestDTO req = new OrderRequestDTO();
                    req.setAddressId(customerAddress.getId());
                    req.setCouponCode("K4CHKFIRST");
                    req.setPaymentMethod("COD");
                    OrderResponseDTO order = orderService.placeOrder(req);
                    checkoutHoldsLock.countDown();
                    assertThat(releaseCheckoutLock.await(10, TimeUnit.SECONDS)).isTrue();
                    return order;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(checkoutHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> deleteFailureFuture = pool.submit(() -> {
                deleteThreadRef.set(Thread.currentThread());
                deleteStarted.countDown();
                try {
                    couponService.deleteCoupon(created.getId());
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            });

            assertThat(deleteStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(deleteThreadRef.get(), 1000);
            assertThat(deleteFailureFuture.isDone()).isFalse();
            releaseCheckoutLock.countDown();

            checkoutFuture.get(15, TimeUnit.SECONDS);
            Throwable deleteError = deleteFailureFuture.get(15, TimeUnit.SECONDS);

            assertThat(deleteError).isInstanceOf(ResponseStatusException.class);
            ResponseStatusException rse = (ResponseStatusException) deleteError;
            assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(rse.getReason()).isEqualTo("Cannot delete coupon with redemption history; deactivate it instead");

            assertThat(couponRepository.findById(created.getId())).isPresent();
            assertThat(couponRepository.findById(created.getId()).orElseThrow().getUsedCount()).isEqualTo(1);
            assertThat(couponUsageRepository.countByCouponIdAndUserId(created.getId(), customer.getId())).isEqualTo(1L);
            assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(customer.getId())).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentAdminDeleteLocksFirstAndCheckoutSeesCouponMissing() throws Exception {
        CouponResponseDTO created = couponService.createCoupon(
                buildCouponRequest("K4DELFIRST", "FIXED", new BigDecimal("20.00"), 10, true, "Delete First"));
        addToCart(customer, listing, 2);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch deleteHoldsLock = new CountDownLatch(1);
            CountDownLatch checkoutStarted = new CountDownLatch(1);
            CountDownLatch releaseDeleteLock = new CountDownLatch(1);
            AtomicReference<Thread> checkoutThreadRef = new AtomicReference<>();

            Future<Void> deleteFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                couponService.deleteCoupon(created.getId());
                deleteHoldsLock.countDown();
                try {
                    assertThat(releaseDeleteLock.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
                return null;
            }));

            assertThat(deleteHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> checkoutErrorFuture = pool.submit(() -> {
                checkoutThreadRef.set(Thread.currentThread());
                authenticate(customer, "CUSTOMER");
                try {
                    OrderRequestDTO req = new OrderRequestDTO();
                    req.setAddressId(customerAddress.getId());
                    req.setCouponCode("K4DELFIRST");
                    req.setPaymentMethod("COD");
                    checkoutStarted.countDown();
                    orderService.placeOrder(req);
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(checkoutStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(checkoutThreadRef.get(), 1000);
            assertThat(checkoutErrorFuture.isDone()).isFalse();
            releaseDeleteLock.countDown();

            deleteFuture.get(15, TimeUnit.SECONDS);
            Throwable checkoutError = checkoutErrorFuture.get(15, TimeUnit.SECONDS);

            assertThat(checkoutError).isInstanceOf(ResponseStatusException.class);
            ResponseStatusException rse = (ResponseStatusException) checkoutError;
            assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(rse.getReason()).contains("was not found");

            assertThat(couponRepository.findById(created.getId())).isEmpty();
            assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(customer.getId())).isEmpty();
            assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(30);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void previouslyManagedStaleCouponEntityCannotBeUnsafelyDeleted() throws Exception {
        CouponResponseDTO created = couponService.createCoupon(
                buildCouponRequest("K4L1STALE", "FIXED", new BigDecimal("20.00"), 10, true, "Stale Delete"));
        addToCart(customer, listing, 2);

        ExecutorService pool = Executors.newFixedThreadPool(1);
        try {
            CountDownLatch adminLoadedStale = new CountDownLatch(1);
            CountDownLatch checkoutCommitted = new CountDownLatch(1);

            Future<Void> checkoutTask = pool.submit(() -> {
                assertThat(adminLoadedStale.await(5, TimeUnit.SECONDS)).isTrue();
                authenticate(customer, "CUSTOMER");
                try {
                    OrderRequestDTO req = new OrderRequestDTO();
                    req.setAddressId(customerAddress.getId());
                    req.setCouponCode("K4L1STALE");
                    req.setPaymentMethod("COD");
                    orderService.placeOrder(req);
                } finally {
                    SecurityContextHolder.clearContext();
                    checkoutCommitted.countDown();
                }
                return null;
            });

            assertThatThrownBy(() -> writeTxTemplate.execute(status -> {
                Coupon stale = couponRepository.findById(created.getId()).orElseThrow();
                assertThat(stale.getUsedCount()).isZero();
                adminLoadedStale.countDown();
                try {
                    assertThat(checkoutCommitted.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
                couponService.deleteCoupon(created.getId());
                return null;
            }))
                    .isInstanceOf(ResponseStatusException.class)
                    .satisfies(ex -> {
                        ResponseStatusException rse = (ResponseStatusException) ex;
                        assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(rse.getReason())
                                .isEqualTo("Cannot delete coupon with redemption history; deactivate it instead");
                    });

            checkoutTask.get(15, TimeUnit.SECONDS);
            assertThat(couponRepository.findById(created.getId())).isPresent();
            assertThat(couponRepository.findById(created.getId()).orElseThrow().getUsedCount()).isEqualTo(1);
            assertThat(couponUsageRepository.countByCouponIdAndUserId(created.getId(), customer.getId())).isEqualTo(1L);
        } finally {
            pool.shutdownNow();
        }
    }

    private void awaitThreadBlockedOrWait(Thread target, long maxWaitMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + maxWaitMs;
        while (System.currentTimeMillis() < deadline) {
            if (target != null) {
                Thread.State state = target.getState();
                if (state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING
                        || state == Thread.State.BLOCKED) {
                    return;
                }
            }
            Thread.sleep(15);
        }
    }

    private CouponRequestDTO buildCouponRequest(
            String code,
            String type,
            BigDecimal value,
            int usageLimit,
            boolean active,
            String description) {
        CouponRequestDTO dto = new CouponRequestDTO();
        dto.setCode(code);
        dto.setDiscountType(type);
        dto.setDiscountValue(value);
        dto.setMinimumOrderValue(new BigDecimal("50.00"));
        dto.setUsageLimit(usageLimit);
        dto.setActive(active);
        dto.setRequiresOrganic(false);
        dto.setDescription(description);
        dto.setStartDate(LocalDateTime.now().minusDays(1));
        dto.setExpiryDate(LocalDateTime.now().plusDays(10));
        return dto;
    }

    private User createUser(String name, String email, String mobile, String roleName) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setMobile(mobile);
        u.setPassword(passwordEncoder.encode("FreshUser12"));
        u.setPreferredMarket(market);
        u.setStatus("ACTIVE");
        u = userRepository.save(u);

        Role role = roleRepository.findByNameIgnoreCase(roleName).orElseGet(() -> {
            Role r = new Role();
            r.setName(roleName);
            return roleRepository.save(r);
        });
        UserRole ur = new UserRole();
        ur.setId(new UserRoleId(u.getId(), role.getId()));
        ur.setUser(u);
        ur.setRole(role);
        userRoleRepository.save(ur);
        return u;
    }

    private Address createDefaultAddress(User user) {
        Address addr = new Address();
        addr.setUser(user);
        addr.setFullName(user.getFullName());
        addr.setMobileNumber(user.getMobile());
        addr.setHouseNo("10");
        addr.setStreetArea("Madhapur");
        addr.setCity("Hyderabad");
        addr.setState("Telangana");
        addr.setPinCode("500081");
        addr.setLabel("Home");
        addr.setIsDefault(true);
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

    private void authenticate(User user, String roleName) {
        CustomUserDetails details = new CustomUserDetails(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getMobile(),
                user.getPassword(),
                "ACTIVE",
                user.getTokenVersion(),
                List.of(new SimpleGrantedAuthority("ROLE_" + roleName)));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }

    private String issueToken(User user, String roleName) {
        CustomUserDetails details = new CustomUserDetails(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getMobile(),
                user.getPassword(),
                "ACTIVE",
                user.getTokenVersion(),
                List.of(new SimpleGrantedAuthority("ROLE_" + roleName)));
        return jwtService.generateToken(details);
    }
}
