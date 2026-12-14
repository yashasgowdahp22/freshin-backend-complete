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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.AddressRequestDTO;
import com.freshin.backend.dto.requestDTO.CartItemRequestDTO;
import com.freshin.backend.dto.requestDTO.CouponRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderCancelRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderStatusUpdateRequestDTO;
import com.freshin.backend.dto.requestDTO.StoreSettingsRequestDTO;
import com.freshin.backend.dto.responseDTO.AddressResponseDTO;
import com.freshin.backend.dto.responseDTO.CheckoutPreviewResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.entity.Address;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Coupon;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Product;
import com.freshin.backend.entity.Supplier;
import com.freshin.backend.entity.User;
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
import com.freshin.backend.repository.PaymentRepository;
import com.freshin.backend.repository.ProductRepository;
import com.freshin.backend.repository.SupplierRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.VendorListingRepository;
import com.freshin.backend.security.CustomUserDetails;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class OrderAndCouponServiceIntegrationTest {

    @Autowired
    private OrderService orderService;
    @Autowired
    private CouponService couponService;
    @Autowired
    private CartService cartService;
    @Autowired
    private AddressService addressService;
    @Autowired
    private StoreSettingsService storeSettingsService;
    @Autowired
    private UserRepository userRepository;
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
    private CouponRepository couponRepository;
    @Autowired
    private CouponUsageRepository couponUsageRepository;
    @Autowired
    private InventoryMovementRepository inventoryMovementRepository;
    @Autowired
    private AddressRepository addressRepository;
    @Autowired
    private CartRepository cartRepository;
    @Autowired
    private CartItemRepository cartItemRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private OrderStatusHistoryRepository orderStatusHistoryRepository;
    @Autowired
    private OrderDeliveryRepository orderDeliveryRepository;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private User customer;
    private User otherCustomer;
    private User admin;
    private VendorListing organicListing;
    private VendorListing regularListing;
    private AddressResponseDTO customerAddress;

    @BeforeEach
    void setUp() {
        StoreSettingsRequestDTO settingsReq = new StoreSettingsRequestDTO();
        settingsReq.setStoreName("Fresh.in");
        settingsReq.setSupportEmail("support@fresh.in");
        settingsReq.setSupportPhone("1800-120-3456");
        settingsReq.setFreeDeliveryThreshold(new BigDecimal("500.00"));
        settingsReq.setStandardDeliveryFee(new BigDecimal("40.00"));
        settingsReq.setSameDayCutoffHour(14);
        storeSettingsService.updateSettings(settingsReq);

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

        customer = createUser("Kavya Sharma", "kavya@fresh.in", "9876501001", market);
        otherCustomer = createUser("Arjun Reddy", "arjun@fresh.in", "9876501002", market);
        admin = createUser("Admin User", "admin.ord@fresh.in", "9876501003", market);

        Category fruits = new Category();
        fruits.setName("Fruits");
        fruits.setEnabled(true);
        fruits = categoryRepository.save(fruits);

        Product organicMango = new Product();
        organicMango.setName("Organic Alphonso Mango");
        organicMango.setCategory(fruits);
        organicMango.setOrganic(true);
        organicMango.setActive(true);
        organicMango = productRepository.save(organicMango);

        Product banana = new Product();
        banana.setName("Robusta Banana");
        banana.setCategory(fruits);
        banana.setOrganic(false);
        banana.setActive(true);
        banana = productRepository.save(banana);

        Supplier supplier = new Supplier();
        supplier.setName("Konkan Orchards");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        organicListing = new VendorListing();
        organicListing.setProduct(organicMango);
        organicListing.setSupplier(supplier);
        organicListing.setMarket(market);
        organicListing.setPrice(new BigDecimal("200.00"));
        organicListing.setUnit("1 kg");
        organicListing.setStockQuantity(10);
        organicListing.setAvailable(true);
        organicListing = vendorListingRepository.save(organicListing);

        regularListing = new VendorListing();
        regularListing.setProduct(banana);
        regularListing.setSupplier(supplier);
        regularListing.setMarket(market);
        regularListing.setPrice(new BigDecimal("60.00"));
        regularListing.setUnit("1 dozen");
        regularListing.setStockQuantity(8);
        regularListing.setAvailable(true);
        regularListing = vendorListingRepository.save(regularListing);

        authenticate(customer, "CUSTOMER");
        AddressRequestDTO addrReq = new AddressRequestDTO();
        addrReq.setFullName("Kavya Sharma");
        addrReq.setMobileNumber("9876501001");
        addrReq.setHouseNo("Plot 42");
        addrReq.setStreetArea("Jubilee Hills");
        addrReq.setCity("Hyderabad");
        addrReq.setState("Telangana");
        addrReq.setPinCode("500033");
        addrReq.setLabel("Home");
        addrReq.setIsDefault(true);
        customerAddress = addressService.createAddress(addrReq);
    }

    @Test
    void transactionalCheckoutComputesTotalsLocksStockAppliesCouponAndClearsCart() {
        CouponRequestDTO couponReq = new CouponRequestDTO();
        couponReq.setCode("ORGANIC20");
        couponReq.setDiscountType("PERCENT");
        couponReq.setDiscountValue(new BigDecimal("20.00"));
        couponReq.setMinimumOrderValue(new BigDecimal("150.00"));
        couponReq.setMaximumDiscount(new BigDecimal("75.00"));
        couponReq.setUsageLimit(5);
        couponReq.setRequiresOrganic(true);
        couponReq.setStartDate(LocalDateTime.now().minusDays(1));
        couponReq.setExpiryDate(LocalDateTime.now().plusDays(10));
        couponService.createCoupon(couponReq);

        CartItemRequestDTO addItem = new CartItemRequestDTO();
        addItem.setVendorListingId(organicListing.getId());
        addItem.setQuantity(2); // 2 * 200 = 400 (< 500 free threshold => +40 delivery fee)
        cartService.addItem(addItem);

        CheckoutPreviewResponseDTO preview = orderService.previewCheckout("organic20");
        assertThat(preview.getCouponValid()).isTrue();
        assertThat(preview.getSubtotal()).isEqualByComparingTo("400.00");
        assertThat(preview.getDeliveryFee()).isEqualByComparingTo("40.00");
        // 20% of 400 = 80, capped at 75.00
        assertThat(preview.getDiscountAmount()).isEqualByComparingTo("75.00");
        assertThat(preview.getTotalAmount()).isEqualByComparingTo("365.00");

        OrderRequestDTO placeReq = new OrderRequestDTO();
        placeReq.setAddressId(customerAddress.getId());
        placeReq.setCouponCode("ORGANIC20");
        placeReq.setPaymentMethod("Cash on Delivery");

        OrderResponseDTO placed = orderService.placeOrder(placeReq);
        assertThat(placed.getOrderNumber()).startsWith("ORD-");
        assertThat(placed.getSubtotal()).isEqualByComparingTo("400.00");
        assertThat(placed.getDeliveryFee()).isEqualByComparingTo("40.00");
        assertThat(placed.getDiscountAmount()).isEqualByComparingTo("75.00");
        assertThat(placed.getTotalAmount()).isEqualByComparingTo("365.00");
        assertThat(placed.getPaymentMethod()).isEqualTo("COD");
        assertThat(placed.getPaymentStatus()).isEqualTo("COD_PENDING");
        assertThat(placed.getStatus()).isEqualTo("PENDING");
        assertThat(placed.getDelivery().getStatus()).isEqualTo("UNASSIGNED");
        assertThat(placed.getStatusHistory()).hasSize(1);

        // Stock deducted from 10 to 8 and movement logged
        VendorListing updatedListing = vendorListingRepository.findById(organicListing.getId()).orElseThrow();
        assertThat(updatedListing.getStockQuantity()).isEqualTo(8);
        assertThat(inventoryMovementRepository.findByVendorListingIdWithDetails(organicListing.getId()))
                .anyMatch(m -> "ORDER_DEDUCTION".equals(m.getMovementType()) && m.getQuantityChanged() == -2);

        // Coupon usage incremented
        assertThat(couponRepository.findByCodeIgnoreCase("ORGANIC20").orElseThrow().getUsedCount()).isEqualTo(1);

        // Cart cleared
        assertThat(cartService.getMyCart().getItems()).isEmpty();

        // Ownership protection on other customer
        authenticate(otherCustomer, "CUSTOMER");
        assertThatThrownBy(() -> orderService.getMyOrderById(placed.getId()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void customerCancellationRestoresStockAndCouponAndEnforcesStatusRestriction() {
        CouponRequestDTO couponReq = new CouponRequestDTO();
        couponReq.setCode("SAVE30");
        couponReq.setDiscountType("FIXED");
        couponReq.setDiscountValue(new BigDecimal("30.00"));
        couponReq.setMinimumOrderValue(new BigDecimal("50.00"));
        couponReq.setUsageLimit(5);
        couponReq.setStartDate(LocalDateTime.now().minusDays(1));
        couponReq.setExpiryDate(LocalDateTime.now().plusDays(10));
        couponService.createCoupon(couponReq);

        CartItemRequestDTO addBanana = new CartItemRequestDTO();
        addBanana.setVendorListingId(regularListing.getId());
        addBanana.setQuantity(2);
        cartService.addItem(addBanana);

        OrderRequestDTO placeReq = new OrderRequestDTO();
        placeReq.setAddressId(customerAddress.getId());
        placeReq.setCouponCode("SAVE30");
        placeReq.setPaymentMethod("COD");
        OrderResponseDTO order = orderService.placeOrder(placeReq);

        assertThat(vendorListingRepository.findById(regularListing.getId()).orElseThrow().getStockQuantity())
                .isEqualTo(6);

        // Coupon usage incremented and recorded
        Coupon savedCoupon = couponRepository.findByCodeIgnoreCase("save30").orElseThrow();
        assertThat(savedCoupon.getUsedCount()).isEqualTo(1);
        assertThat(couponUsageRepository.findByOrderId(order.getId())).isPresent();

        OrderCancelRequestDTO cancelReq = new OrderCancelRequestDTO();
        cancelReq.setReason("Ordered wrong item");
        OrderResponseDTO cancelled = orderService.cancelMyOrder(order.getId(), cancelReq);

        assertThat(cancelled.getStatus()).isEqualTo("CANCELLED");
        assertThat(vendorListingRepository.findById(regularListing.getId()).orElseThrow().getStockQuantity())
                .isEqualTo(8);
        assertThat(couponRepository.findByCodeIgnoreCase("SAVE30").orElseThrow().getUsedCount()).isEqualTo(0);
        assertThat(couponUsageRepository.findByOrderId(order.getId())).isEmpty();

        // Customer can validate and apply the coupon again after cancellation
        cartService.addItem(addBanana);
        CheckoutPreviewResponseDTO revalidated = orderService.previewCheckout("save30");
        assertThat(revalidated.getCouponValid()).isTrue();
        assertThat(revalidated.getDiscountAmount()).isEqualByComparingTo("30.00");
    }

    @Test
    void cancellationAcquiresCouponLockByIdBeforeDecrementingUsedCountAndDeletingUsage() throws Exception {
        TransactionTemplate requiresNewTx = new TransactionTemplate(transactionManager);
        requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        record CommittedIds(
                Long marketId,
                Long categoryId,
                Long productId,
                Long supplierId,
                Long listingId,
                Long userId,
                Long addressId,
                Long couponId,
                Long orderId) {}

        CommittedIds ids = requiresNewTx.execute(status -> {
            Market m = new Market();
            m.setCode("K2CAN");
            m.setName("K2 Cancel City");
            m.setLabel("K2 Cancel City");
            m.setHubName("K2 Hub");
            m.setCity("Hyderabad");
            m.setState("Telangana");
            m.setPincode("500099");
            m.setActive(true);
            m = marketRepository.save(m);

            Category c = new Category();
            c.setName("K2 Cancel Cat");
            c.setEnabled(true);
            c = categoryRepository.save(c);

            Product p = new Product();
            p.setName("K2 Cancel Banana");
            p.setCategory(c);
            p.setOrganic(false);
            p.setActive(true);
            p = productRepository.save(p);

            Supplier s = new Supplier();
            s.setName("K2 Cancel Supplier");
            s.setActive(true);
            s = supplierRepository.save(s);

            VendorListing vl = new VendorListing();
            vl.setProduct(p);
            vl.setSupplier(s);
            vl.setMarket(m);
            vl.setPrice(new BigDecimal("100.00"));
            vl.setUnit("1 kg");
            vl.setStockQuantity(5);
            vl.setAvailable(true);
            vl = vendorListingRepository.save(vl);

            User u = createUser("K2 Canceller", "k2.canceller@fresh.in", "9876501099", m);
            Address addr = new Address();
            addr.setUser(u);
            addr.setFullName(u.getFullName());
            addr.setMobileNumber(u.getMobile());
            addr.setHouseNo("12");
            addr.setStreetArea("Road");
            addr.setCity("Hyderabad");
            addr.setState("Telangana");
            addr.setPinCode("500099");
            addr.setLabel("Home");
            addr.setIsDefault(true);
            addr = addressRepository.save(addr);

            CouponRequestDTO couponReq = new CouponRequestDTO();
            couponReq.setCode("K2CAN20");
            couponReq.setDiscountType("FIXED");
            couponReq.setDiscountValue(new BigDecimal("20.00"));
            couponReq.setMinimumOrderValue(new BigDecimal("50.00"));
            couponReq.setUsageLimit(5);
            couponReq.setStartDate(LocalDateTime.now().minusDays(1));
            couponReq.setExpiryDate(LocalDateTime.now().plusDays(10));
            var createdCoupon = couponService.createCoupon(couponReq);

            authenticate(u, "CUSTOMER");
            try {
                CartItemRequestDTO addItem = new CartItemRequestDTO();
                addItem.setVendorListingId(vl.getId());
                addItem.setQuantity(1);
                cartService.addItem(addItem);

                OrderRequestDTO placeReq = new OrderRequestDTO();
                placeReq.setAddressId(addr.getId());
                placeReq.setCouponCode("k2can20");
                placeReq.setPaymentMethod("COD");
                OrderResponseDTO placed = orderService.placeOrder(placeReq);
                return new CommittedIds(
                        m.getId(), c.getId(), p.getId(), s.getId(), vl.getId(),
                        u.getId(), addr.getId(), createdCoupon.getId(), placed.getId());
            } finally {
                SecurityContextHolder.clearContext();
            }
        });

        assertThat(ids).isNotNull();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch couponLockedById = new CountDownLatch(1);
            CountDownLatch cancelStarted = new CountDownLatch(1);
            CountDownLatch releaseCouponLock = new CountDownLatch(1);
            AtomicReference<Thread> cancelThreadRef = new AtomicReference<>();

            Future<Integer> lockHolderFuture = pool.submit(() -> requiresNewTx.execute(status -> {
                Coupon lockedCoupon = couponRepository.findByIdForUpdate(ids.couponId()).orElseThrow();
                assertThat(lockedCoupon.getUsedCount()).isEqualTo(1);
                couponLockedById.countDown();
                try {
                    assertThat(releaseCouponLock.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
                return lockedCoupon.getUsedCount();
            }));

            assertThat(couponLockedById.await(5, TimeUnit.SECONDS)).isTrue();

            User targetUser = requiresNewTx.execute(s -> userRepository.findById(ids.userId()).orElseThrow());
            Future<OrderResponseDTO> cancelFuture = pool.submit(() -> {
                cancelThreadRef.set(Thread.currentThread());
                authenticate(targetUser, "CUSTOMER");
                try {
                    OrderCancelRequestDTO cancelReq = new OrderCancelRequestDTO();
                    cancelReq.setReason("Lock check");
                    cancelStarted.countDown();
                    return orderService.cancelMyOrder(ids.orderId(), cancelReq);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(cancelStarted.await(5, TimeUnit.SECONDS)).isTrue();
            long deadline = System.currentTimeMillis() + 1000;
            while (System.currentTimeMillis() < deadline) {
                Thread t = cancelThreadRef.get();
                if (t != null && (t.getState() == Thread.State.WAITING
                        || t.getState() == Thread.State.TIMED_WAITING
                        || t.getState() == Thread.State.BLOCKED)) {
                    break;
                }
                Thread.sleep(15);
            }
            assertThat(cancelFuture.isDone()).isFalse();
            releaseCouponLock.countDown();

            lockHolderFuture.get(15, TimeUnit.SECONDS);
            OrderResponseDTO cancelled = cancelFuture.get(15, TimeUnit.SECONDS);
            assertThat(cancelled.getStatus()).isEqualTo("CANCELLED");

            requiresNewTx.executeWithoutResult(status -> {
                assertThat(couponRepository.findById(ids.couponId()).orElseThrow().getUsedCount()).isEqualTo(0);
                assertThat(couponUsageRepository.findByOrderId(ids.orderId())).isEmpty();
            });
        } finally {
            pool.shutdownNow();
            requiresNewTx.executeWithoutResult(status -> {
                paymentRepository.findTopByOrderIdOrderByCreatedAtDesc(ids.orderId()).ifPresent(paymentRepository::delete);
                couponUsageRepository.findByOrderId(ids.orderId()).ifPresent(couponUsageRepository::delete);
                orderDeliveryRepository.findByOrderId(ids.orderId()).ifPresent(orderDeliveryRepository::delete);
                orderStatusHistoryRepository.deleteAll(orderStatusHistoryRepository.findAll()
                        .stream().filter(h -> h.getOrder().getId().equals(ids.orderId())).toList());
                orderRepository.deleteById(ids.orderId());
                cartRepository.findByUserId(ids.userId()).ifPresent(cart -> {
                    cartItemRepository.deleteByCartId(cart.getId());
                    cartRepository.deleteById(cart.getId());
                });
                addressRepository.deleteById(ids.addressId());
                couponRepository.deleteById(ids.couponId());
                inventoryMovementRepository.deleteAll(inventoryMovementRepository.findByVendorListingIdWithDetails(ids.listingId()));
                vendorListingRepository.deleteById(ids.listingId());
                productRepository.deleteById(ids.productId());
                categoryRepository.deleteById(ids.categoryId());
                supplierRepository.deleteById(ids.supplierId());
                userRepository.deleteById(ids.userId());
                marketRepository.deleteById(ids.marketId());
            });
            authenticate(customer, "CUSTOMER");
        }
    }

    @Test
    void adminStateMachineDeliversCodOrderAndRejectsInvalidTransitions() {
        CartItemRequestDTO addItem = new CartItemRequestDTO();
        addItem.setVendorListingId(organicListing.getId());
        addItem.setQuantity(1);
        cartService.addItem(addItem);

        OrderRequestDTO placeReq = new OrderRequestDTO();
        placeReq.setAddressId(customerAddress.getId());
        placeReq.setPaymentMethod("COD");
        OrderResponseDTO order = orderService.placeOrder(placeReq);

        authenticate(admin, "ADMIN");
        OrderStatusUpdateRequestDTO confirmReq = new OrderStatusUpdateRequestDTO();
        confirmReq.setStatus("CONFIRMED");
        orderService.updateOrderStatus(order.getId(), confirmReq);

        // Customer cannot cancel once PACKED
        OrderStatusUpdateRequestDTO packReq = new OrderStatusUpdateRequestDTO();
        packReq.setStatus("PACKED");
        orderService.updateOrderStatus(order.getId(), packReq);

        authenticate(customer, "CUSTOMER");
        assertThatThrownBy(() -> orderService.cancelMyOrder(order.getId(), null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        authenticate(admin, "ADMIN");
        OrderStatusUpdateRequestDTO deliverReq = new OrderStatusUpdateRequestDTO();
        deliverReq.setStatus("DELIVERED");
        OrderResponseDTO delivered = orderService.updateOrderStatus(order.getId(), deliverReq);
        assertThat(delivered.getStatus()).isEqualTo("DELIVERED");
        assertThat(delivered.getPaymentStatus()).isEqualTo("PAID");

        OrderStatusUpdateRequestDTO invalidBackReq = new OrderStatusUpdateRequestDTO();
        invalidBackReq.setStatus("PENDING");
        assertThatThrownBy(() -> orderService.updateOrderStatus(order.getId(), invalidBackReq))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    private User createUser(String name, String email, String mobile, Market market) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setMobile(mobile);
        u.setPassword("$2a$10$dummyhash");
        u.setPreferredMarket(market);
        u.setStatus("ACTIVE");
        return userRepository.save(u);
    }

    private void authenticate(User user, String role) {
        CustomUserDetails details = new CustomUserDetails(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getMobile(),
                user.getPassword(),
                "ACTIVE",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }
}
