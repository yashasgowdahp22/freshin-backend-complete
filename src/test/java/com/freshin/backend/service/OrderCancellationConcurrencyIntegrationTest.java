package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.freshin.backend.dto.requestDTO.CartItemRequestDTO;
import com.freshin.backend.dto.requestDTO.CouponRequestDTO;
import com.freshin.backend.dto.requestDTO.InventoryAdjustmentRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderCancelRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderStatusUpdateRequestDTO;
import com.freshin.backend.dto.responseDTO.CouponResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.entity.Address;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Coupon;
import com.freshin.backend.entity.InventoryMovement;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Order;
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

@SpringBootTest
@ActiveProfiles("test")
class OrderCancellationConcurrencyIntegrationTest {

    @Autowired
    private OrderService orderService;
    @Autowired
    private CartService cartService;
    @Autowired
    private CouponService couponService;
    @Autowired
    private InventoryService inventoryService;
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
    private OrderStatusHistoryRepository orderStatusHistoryRepository;
    @Autowired
    private OrderDeliveryRepository orderDeliveryRepository;
    @Autowired
    private PaymentAttemptRepository paymentAttemptRepository;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private InventoryMovementRepository inventoryMovementRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private TransactionTemplate baseTransactionTemplate;

    private TransactionTemplate writeTxTemplate;
    private Market market;
    private VendorListing listing;
    private User customer;
    private User secondCustomer;
    private User admin;
    private Address customerAddress;
    private Address secondCustomerAddress;

    @BeforeEach
    void setUp() {
        writeTxTemplate = new TransactionTemplate(baseTransactionTemplate.getTransactionManager());
        writeTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        writeTxTemplate.setReadOnly(false);

        market = new Market();
        market.setCode("I1TEST");
        market.setName("Hyderabad");
        market.setLabel("Hyderabad, Telangana");
        market.setHubName("Bowenpally Hub");
        market.setCity("Hyderabad");
        market.setState("Telangana");
        market.setPincode("500009");
        market.setActive(true);
        market = marketRepository.save(market);

        Category cat = new Category();
        cat.setName("I1 Fruits");
        cat.setEnabled(true);
        cat = categoryRepository.save(cat);

        Product product = new Product();
        product.setName("I1 Alphonso Mango");
        product.setCategory(cat);
        product.setOrganic(true);
        product.setActive(true);
        product = productRepository.save(product);

        Supplier supplier = new Supplier();
        supplier.setName("I1 Orchards");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        listing = new VendorListing();
        listing.setProduct(product);
        listing.setSupplier(supplier);
        listing.setMarket(market);
        listing.setPrice(new BigDecimal("100.00"));
        listing.setUnit("1 kg");
        listing.setStockQuantity(10);
        listing.setAvailable(true);
        listing = vendorListingRepository.save(listing);

        customer = createUser("I1 Customer", "i1.customer@fresh.in", "9876541001", "CUSTOMER");
        secondCustomer = createUser("I1 Buyer Two", "i1.buyer2@fresh.in", "9876541002", "CUSTOMER");
        admin = createUser("I1 Admin", "i1.admin@fresh.in", "9876541003", "ADMIN");
        customerAddress = createDefaultAddress(customer);
        secondCustomerAddress = createDefaultAddress(secondCustomer);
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
    void customerCancellationRestoresStockRecordsMovementAndReversesCouponUsage() {
        CouponResponseDTO coupon = createCoupon("I1CUST20");
        OrderResponseDTO order = placeCodOrder(customer, customerAddress.getId(), 2, coupon.getCode());

        assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(8);
        assertThat(couponRepository.findById(coupon.getId()).orElseThrow().getUsedCount()).isEqualTo(1);
        assertThat(couponUsageRepository.findByOrderId(order.getId())).isPresent();

        authenticate(customer, "CUSTOMER");
        OrderCancelRequestDTO cancelReq = new OrderCancelRequestDTO();
        cancelReq.setReason("Customer changed mind");
        OrderResponseDTO cancelled = orderService.cancelMyOrder(order.getId(), cancelReq);
        SecurityContextHolder.clearContext();

        assertThat(cancelled.getStatus()).isEqualTo("CANCELLED");
        assertThat(cancelled.getPaymentStatus()).isEqualTo("CANCELLED");
        assertThat(cancelled.getDelivery().getStatus()).isEqualTo("CANCELLED");
        assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(10);

        List<InventoryMovement> movements = inventoryMovementRepository.findByVendorListingIdWithDetails(listing.getId());
        assertThat(movements).hasSize(2);
        InventoryMovement restore = movements.get(0);
        assertThat(restore.getMovementType()).isEqualTo("ORDER_RESTORE");
        assertThat(restore.getPreviousStock()).isEqualTo(8);
        assertThat(restore.getQuantityChanged()).isEqualTo(2);
        assertThat(restore.getNewStock()).isEqualTo(10);

        assertThat(couponRepository.findById(coupon.getId()).orElseThrow().getUsedCount()).isEqualTo(0);
        assertThat(couponUsageRepository.findByOrderId(order.getId())).isEmpty();
    }

    @Test
    void adminCancellationRestoresStockRecordsMovementAndReversesCouponUsage() {
        CouponResponseDTO coupon = createCoupon("I1ADM20");
        OrderResponseDTO order = placeCodOrder(customer, customerAddress.getId(), 3, coupon.getCode());

        assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(7);

        authenticate(admin, "ADMIN");
        OrderStatusUpdateRequestDTO upd = new OrderStatusUpdateRequestDTO();
        upd.setStatus("CANCELLED");
        upd.setDescription("Out of delivery slot");
        OrderResponseDTO cancelled = orderService.updateOrderStatus(order.getId(), upd);
        SecurityContextHolder.clearContext();

        assertThat(cancelled.getStatus()).isEqualTo("CANCELLED");
        assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(10);

        InventoryMovement restore = inventoryMovementRepository.findByVendorListingIdWithDetails(listing.getId()).get(0);
        assertThat(restore.getMovementType()).isEqualTo("ORDER_RESTORE");
        assertThat(restore.getPreviousStock()).isEqualTo(7);
        assertThat(restore.getQuantityChanged()).isEqualTo(3);
        assertThat(restore.getNewStock()).isEqualTo(10);

        assertThat(couponRepository.findById(coupon.getId()).orElseThrow().getUsedCount()).isEqualTo(0);
        assertThat(couponUsageRepository.findByOrderId(order.getId())).isEmpty();
    }

    @Test
    void concurrentInventoryAdjustmentFollowedByCustomerCancellationUsesFreshStockAndVersion() throws Exception {
        CouponResponseDTO coupon = createCoupon("I1RACEC1");
        OrderResponseDTO order = placeCodOrder(customer, customerAddress.getId(), 2, coupon.getCode()); // 10 -> 8

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch adjustHoldsLock = new CountDownLatch(1);
            CountDownLatch cancelStarted = new CountDownLatch(1);
            CountDownLatch releaseAdjust = new CountDownLatch(1);
            AtomicReference<Thread> cancelThreadRef = new AtomicReference<>();

            Future<Integer> adjustFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(admin, "ADMIN");
                try {
                    InventoryAdjustmentRequestDTO adj = new InventoryAdjustmentRequestDTO();
                    adj.setQuantityChanged(5); // 8 -> 13
                    adj.setMovementType("RESTOCK");
                    adj.setReason("Concurrent hub restock");
                    int newStock = inventoryService.adjustStock(listing.getId(), adj).getNewStock();
                    adjustHoldsLock.countDown();
                    assertThat(releaseAdjust.await(10, TimeUnit.SECONDS)).isTrue();
                    return newStock;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(adjustHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<OrderResponseDTO> cancelFuture = pool.submit(() -> {
                cancelThreadRef.set(Thread.currentThread());
                authenticate(customer, "CUSTOMER");
                try {
                    OrderCancelRequestDTO cr = new OrderCancelRequestDTO();
                    cr.setReason("Concurrent cancel");
                    cancelStarted.countDown();
                    return orderService.cancelMyOrder(order.getId(), cr);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(cancelStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(cancelThreadRef.get(), 1000);
            assertThat(cancelFuture.isDone()).isFalse();
            releaseAdjust.countDown();

            assertThat(adjustFuture.get(15, TimeUnit.SECONDS)).isEqualTo(13);
            OrderResponseDTO cancelled = cancelFuture.get(15, TimeUnit.SECONDS);
            assertThat(cancelled.getStatus()).isEqualTo("CANCELLED");

            VendorListing updatedListing = vendorListingRepository.findById(listing.getId()).orElseThrow();
            assertThat(updatedListing.getStockQuantity()).isEqualTo(15);

            List<InventoryMovement> movements = inventoryMovementRepository.findByVendorListingIdWithDetails(listing.getId());
            InventoryMovement restore = movements.stream()
                    .filter(m -> "ORDER_RESTORE".equals(m.getMovementType()))
                    .findFirst()
                    .orElseThrow();
            assertThat(restore.getPreviousStock()).isEqualTo(13);
            assertThat(restore.getQuantityChanged()).isEqualTo(2);
            assertThat(restore.getNewStock()).isEqualTo(15);

            Coupon persistedCoupon = couponRepository.findById(coupon.getId()).orElseThrow();
            assertThat(persistedCoupon.getUsedCount()).isEqualTo(0);
            assertThat(couponUsageRepository.findByOrderId(order.getId())).isEmpty();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentInventoryAdjustmentFollowedByAdminCancellationUsesFreshStockAndVersion() throws Exception {
        OrderResponseDTO order = placeCodOrder(customer, customerAddress.getId(), 2, null); // 10 -> 8

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch adjustHoldsLock = new CountDownLatch(1);
            CountDownLatch cancelStarted = new CountDownLatch(1);
            CountDownLatch releaseAdjust = new CountDownLatch(1);
            AtomicReference<Thread> cancelThreadRef = new AtomicReference<>();

            Future<Integer> adjustFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(admin, "ADMIN");
                try {
                    InventoryAdjustmentRequestDTO adj = new InventoryAdjustmentRequestDTO();
                    adj.setQuantityChanged(4); // 8 -> 12
                    adj.setMovementType("RESTOCK");
                    adj.setReason("Concurrent restock before admin cancel");
                    int newStock = inventoryService.adjustStock(listing.getId(), adj).getNewStock();
                    adjustHoldsLock.countDown();
                    assertThat(releaseAdjust.await(10, TimeUnit.SECONDS)).isTrue();
                    return newStock;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(adjustHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<OrderResponseDTO> adminCancelFuture = pool.submit(() -> {
                cancelThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    OrderStatusUpdateRequestDTO upd = new OrderStatusUpdateRequestDTO();
                    upd.setStatus("CANCELLED");
                    upd.setDescription("Admin concurrent cancel");
                    cancelStarted.countDown();
                    return orderService.updateOrderStatus(order.getId(), upd);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(cancelStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(cancelThreadRef.get(), 1000);
            assertThat(adminCancelFuture.isDone()).isFalse();
            releaseAdjust.countDown();

            assertThat(adjustFuture.get(15, TimeUnit.SECONDS)).isEqualTo(12);
            OrderResponseDTO cancelled = adminCancelFuture.get(15, TimeUnit.SECONDS);
            assertThat(cancelled.getStatus()).isEqualTo("CANCELLED");

            assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(14);
            InventoryMovement restore = inventoryMovementRepository.findByVendorListingIdWithDetails(listing.getId()).stream()
                    .filter(m -> "ORDER_RESTORE".equals(m.getMovementType()))
                    .findFirst()
                    .orElseThrow();
            assertThat(restore.getPreviousStock()).isEqualTo(12);
            assertThat(restore.getQuantityChanged()).isEqualTo(2);
            assertThat(restore.getNewStock()).isEqualTo(14);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentCheckoutAndCustomerCancellationSerializeAndRestoreAccurately() throws Exception {
        OrderResponseDTO order = placeCodOrder(customer, customerAddress.getId(), 2, null); // 10 -> 8

        authenticate(secondCustomer, "CUSTOMER");
        cartService.addItem(addReq(listing.getId(), 3));
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch checkoutHoldsLock = new CountDownLatch(1);
            CountDownLatch cancelStarted = new CountDownLatch(1);
            CountDownLatch releaseCheckout = new CountDownLatch(1);
            AtomicReference<Thread> cancelThreadRef = new AtomicReference<>();

            Future<OrderResponseDTO> checkoutFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(secondCustomer, "CUSTOMER");
                try {
                    OrderRequestDTO req = new OrderRequestDTO();
                    req.setAddressId(secondCustomerAddress.getId());
                    req.setPaymentMethod("COD");
                    OrderResponseDTO placed = orderService.placeOrder(req); // 8 -> 5
                    checkoutHoldsLock.countDown();
                    assertThat(releaseCheckout.await(10, TimeUnit.SECONDS)).isTrue();
                    return placed;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(checkoutHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<OrderResponseDTO> cancelFuture = pool.submit(() -> {
                cancelThreadRef.set(Thread.currentThread());
                authenticate(customer, "CUSTOMER");
                try {
                    OrderCancelRequestDTO cr = new OrderCancelRequestDTO();
                    cr.setReason("Cancel during other checkout");
                    cancelStarted.countDown();
                    return orderService.cancelMyOrder(order.getId(), cr);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(cancelStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(cancelThreadRef.get(), 1000);
            assertThat(cancelFuture.isDone()).isFalse();
            releaseCheckout.countDown();

            checkoutFuture.get(15, TimeUnit.SECONDS);
            OrderResponseDTO cancelled = cancelFuture.get(15, TimeUnit.SECONDS);
            assertThat(cancelled.getStatus()).isEqualTo("CANCELLED");

            assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(7);
            List<InventoryMovement> movements = inventoryMovementRepository.findByVendorListingIdWithDetails(listing.getId());
            InventoryMovement latest = movements.get(0);
            assertThat(latest.getMovementType()).isEqualTo("ORDER_RESTORE");
            assertThat(latest.getPreviousStock()).isEqualTo(5);
            assertThat(latest.getQuantityChanged()).isEqualTo(2);
            assertThat(latest.getNewStock()).isEqualTo(7);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void failedCancellationRollsBackStockRestorationMovementAndOrderStateAtomically() {
        CouponResponseDTO coupon = createCoupon("I1ROLL20");
        OrderResponseDTO order = placeCodOrder(customer, customerAddress.getId(), 2, coupon.getCode()); // 10 -> 8

        // Case A: Enclosing transaction fails after cancelMyOrder executes
        writeTxTemplate.executeWithoutResult(status -> {
            authenticate(customer, "CUSTOMER");
            try {
                orderService.cancelMyOrder(order.getId(), null);
                status.setRollbackOnly();
            } finally {
                SecurityContextHolder.clearContext();
            }
        });

        assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(8);
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus()).isEqualTo("PENDING");
        assertThat(couponRepository.findById(coupon.getId()).orElseThrow().getUsedCount()).isEqualTo(1);
        assertThat(couponUsageRepository.findByOrderId(order.getId())).isPresent();
        assertThat(inventoryMovementRepository.findByVendorListingIdWithDetails(listing.getId()))
                .noneMatch(m -> "ORDER_RESTORE".equals(m.getMovementType()));

        // Case B: Constraint failure during ORDER_RESTORE movement insert after listing stock write in applyCancellation
        authenticate(customer, "CUSTOMER");
        OrderCancelRequestDTO oversizedReasonReq = new OrderCancelRequestDTO();
        oversizedReasonReq.setReason("R".repeat(495));
        assertThatThrownBy(() -> orderService.cancelMyOrder(order.getId(), oversizedReasonReq))
                .isInstanceOf(DataIntegrityViolationException.class);
        SecurityContextHolder.clearContext();

        assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity()).isEqualTo(8);
        Order unchangedOrder = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(unchangedOrder.getStatus()).isEqualTo("PENDING");
        assertThat(unchangedOrder.getPaymentStatus()).isEqualTo("COD_PENDING");
        assertThat(couponRepository.findById(coupon.getId()).orElseThrow().getUsedCount()).isEqualTo(1);
        assertThat(couponUsageRepository.findByOrderId(order.getId())).isPresent();
        assertThat(inventoryMovementRepository.findByVendorListingIdWithDetails(listing.getId()))
                .noneMatch(m -> "ORDER_RESTORE".equals(m.getMovementType()));
    }

    private OrderResponseDTO placeCodOrder(User actor, Long addressId, int quantity, String couponCode) {
        authenticate(actor, "CUSTOMER");
        try {
            cartService.addItem(addReq(listing.getId(), quantity));
            OrderRequestDTO req = new OrderRequestDTO();
            req.setAddressId(addressId);
            req.setCouponCode(couponCode);
            req.setPaymentMethod("COD");
            return orderService.placeOrder(req);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private CouponResponseDTO createCoupon(String code) {
        CouponRequestDTO couponReq = new CouponRequestDTO();
        couponReq.setCode(code);
        couponReq.setDiscountType("FIXED");
        couponReq.setDiscountValue(new BigDecimal("20.00"));
        couponReq.setMinimumOrderValue(new BigDecimal("50.00"));
        couponReq.setUsageLimit(10);
        couponReq.setStartDate(LocalDateTime.now().minusDays(1));
        couponReq.setExpiryDate(LocalDateTime.now().plusDays(10));
        return couponService.createCoupon(couponReq);
    }

    private CartItemRequestDTO addReq(Long listingId, int qty) {
        CartItemRequestDTO req = new CartItemRequestDTO();
        req.setVendorListingId(listingId);
        req.setQuantity(qty);
        return req;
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

    private User createUser(String name, String email, String mobile, String roleName) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setMobile(mobile);
        u.setPassword(passwordEncoder.encode("FreshUser12"));
        u.setPreferredMarket(market);
        u.setStatus("ACTIVE");
        u = userRepository.save(u);

        Role r = roleRepository.findByNameIgnoreCase(roleName).orElseGet(() -> {
            Role newRole = new Role();
            newRole.setName(roleName);
            return roleRepository.save(newRole);
        });
        UserRole ur = new UserRole();
        ur.setId(new UserRoleId(u.getId(), r.getId()));
        ur.setUser(u);
        ur.setRole(r);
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
}
