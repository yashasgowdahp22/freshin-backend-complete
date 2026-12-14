package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Comparator;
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
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.CartItemRequestDTO;
import com.freshin.backend.dto.requestDTO.InventoryAdjustmentRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderRequestDTO;
import com.freshin.backend.dto.requestDTO.ProductRequestDTO;
import com.freshin.backend.dto.requestDTO.VendorListingRequestDTO;
import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.dto.responseDTO.ProductResponseDTO;
import com.freshin.backend.entity.Address;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.InventoryMovement;
import com.freshin.backend.entity.Market;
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
class ProductStockConcurrencyIntegrationTest {

    @Autowired
    private ProductService productService;
    @Autowired
    private VendorListingService vendorListingService;
    @Autowired
    private InventoryService inventoryService;
    @Autowired
    private CartService cartService;
    @Autowired
    private OrderService orderService;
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
    private Market marketOne;
    private Market marketTwo;
    private Category category;
    private Supplier supplier;
    private User admin;
    private User customer;
    private Address customerAddress;

    @BeforeEach
    void setUp() {
        writeTxTemplate = new TransactionTemplate(baseTransactionTemplate.getTransactionManager());
        writeTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        writeTxTemplate.setReadOnly(false);

        marketOne = createMarket("I2M1", "Hyderabad", "500009");
        marketTwo = createMarket("I2M2", "Bengaluru", "560002");

        category = new Category();
        category.setName("I2 Fresh Produce");
        category.setEnabled(true);
        category = categoryRepository.save(category);

        supplier = new Supplier();
        supplier.setName("I2 Valley Farms");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        admin = createUser("I2 Admin", "i2.admin@fresh.in", "9876542001", marketOne, "ADMIN");
        customer = createUser("I2 Customer", "i2.cust@fresh.in", "9876542002", marketOne, "CUSTOMER");
        customerAddress = createAddress(customer);
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        paymentAttemptRepository.deleteAll();
        paymentRepository.deleteAll();
        orderDeliveryRepository.deleteAll();
        orderStatusHistoryRepository.deleteAll();
        orderRepository.deleteAll();
        cartItemRepository.deleteAll();
        cartRepository.deleteAll();
        addressRepository.deleteAll();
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
    void omittedStockOnProductUpdatePreservesExistingStockAndCreatesNoMovement() {
        authenticate(admin, "ADMIN");
        ProductResponseDTO created = productService.createProduct(
                buildProductReq("I2 Guava", new BigDecimal("80.00"), 15, marketOne.getId(), false));
        Long productId = created.getId();
        Long listingId = created.getVendors().get(0).getId();

        // Metadata + price update with omitted (null) stockQuantity
        ProductRequestDTO updateWithPricingOmittedStock = buildProductReq(
                "I2 Pink Guava", new BigDecimal("90.00"), null, marketOne.getId(), false);
        ProductResponseDTO updated = productService.updateProduct(productId, updateWithPricingOmittedStock);

        assertThat(updated.getName()).isEqualTo("I2 Pink Guava");
        assertThat(updated.getStockQuantity()).isEqualTo(15);

        VendorListing persisted = vendorListingRepository.findById(listingId).orElseThrow();
        assertThat(persisted.getStockQuantity()).isEqualTo(15);
        assertThat(persisted.getPrice()).isEqualByComparingTo("90.00");

        List<InventoryMovement> movements = loadMovementsNewestFirst(listingId);
        assertThat(movements).hasSize(1);
        assertThat(movements.get(0).getMovementType()).isEqualTo("RESTOCK");
        assertThat(movements.get(0).getNewStock()).isEqualTo(15);
    }

    @Test
    void explicitZeroAndPositiveStockUpdatesRecordAccurateMovements() {
        authenticate(admin, "ADMIN");
        ProductResponseDTO created = productService.createProduct(
                buildProductReq("I2 Mango", new BigDecimal("120.00"), 12, marketOne.getId(), false));
        Long productId = created.getId();
        Long listingId = created.getVendors().get(0).getId();

        // Explicit positive update: 12 -> 25
        ProductResponseDTO restocked = productService.updateProduct(
                productId, buildProductReq("I2 Mango", new BigDecimal("120.00"), 25, marketOne.getId(), false));
        assertThat(restocked.getStockQuantity()).isEqualTo(25);

        // Explicit zero update: 25 -> 0
        ProductResponseDTO zeroed = productService.updateProduct(
                productId, buildProductReq("I2 Mango", new BigDecimal("120.00"), 0, marketOne.getId(), false));
        assertThat(zeroed.getStockQuantity()).isEqualTo(0);

        // Repeated explicit zero update: 0 -> 0 creates no redundant movement
        productService.updateProduct(
                productId, buildProductReq("I2 Mango", new BigDecimal("125.00"), 0, marketOne.getId(), false));

        List<InventoryMovement> movements = loadMovementsNewestFirst(listingId);
        assertThat(movements).hasSize(3);
        assertThat(movements.get(0).getMovementType()).isEqualTo("MANUAL_ADJUSTMENT");
        assertThat(movements.get(0).getPreviousStock()).isEqualTo(25);
        assertThat(movements.get(0).getQuantityChanged()).isEqualTo(-25);
        assertThat(movements.get(0).getNewStock()).isEqualTo(0);

        assertThat(movements.get(1).getMovementType()).isEqualTo("RESTOCK");
        assertThat(movements.get(1).getPreviousStock()).isEqualTo(12);
        assertThat(movements.get(1).getQuantityChanged()).isEqualTo(13);
        assertThat(movements.get(1).getNewStock()).isEqualTo(25);
    }

    @Test
    void concurrentAdjustStockAndProductUpdateSerializeCleanlyWithoutLostOrConflictingUpdates() throws Exception {
        authenticate(admin, "ADMIN");
        ProductResponseDTO created = productService.createProduct(
                buildProductReq("I2 Apple", new BigDecimal("140.00"), 10, marketOne.getId(), false));
        SecurityContextHolder.clearContext();
        Long productId = created.getId();
        Long listingId = created.getVendors().get(0).getId();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // AdjustStock holds VendorListing lock (+5: 10 -> 15); updateProduct waits and sets 30 -> final 30 with prev=15
            CountDownLatch adjustHoldsLock = new CountDownLatch(1);
            CountDownLatch updateStarted = new CountDownLatch(1);
            CountDownLatch releaseAdjust = new CountDownLatch(1);
            AtomicReference<Thread> updateThreadRef = new AtomicReference<>();

            Future<Integer> adjustFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(admin, "ADMIN");
                try {
                    InventoryAdjustmentRequestDTO adj = new InventoryAdjustmentRequestDTO();
                    adj.setQuantityChanged(5);
                    adj.setMovementType("RESTOCK");
                    adj.setReason("Concurrent restock");
                    int newStock = inventoryService.adjustStock(listingId, adj).getNewStock();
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

            Future<ProductResponseDTO> updateFuture = pool.submit(() -> {
                updateThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    updateStarted.countDown();
                    return productService.updateProduct(
                            productId, buildProductReq("I2 Apple", new BigDecimal("150.00"), 30, marketOne.getId(), false));
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(updateStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(updateThreadRef.get(), 1000);
            assertThat(updateFuture.isDone()).isFalse();
            releaseAdjust.countDown();

            assertThat(adjustFuture.get(15, TimeUnit.SECONDS)).isEqualTo(15);
            ProductResponseDTO updated = updateFuture.get(15, TimeUnit.SECONDS);
            assertThat(updated.getStockQuantity()).isEqualTo(30);

            // Now reverse: updateProduct (omitted stock) holds listing lock; adjustStock (+4) waits -> 34
            CountDownLatch updateHoldsLock = new CountDownLatch(1);
            CountDownLatch adjustStarted = new CountDownLatch(1);
            CountDownLatch releaseUpdate = new CountDownLatch(1);
            AtomicReference<Thread> adjustThreadRef = new AtomicReference<>();

            Future<ProductResponseDTO> updateHoldFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(admin, "ADMIN");
                try {
                    ProductResponseDTO res = productService.updateProduct(
                            productId, buildProductReq("I2 Apple Reserve", new BigDecimal("155.00"), null, marketOne.getId(), false));
                    updateHoldsLock.countDown();
                    assertThat(releaseUpdate.await(10, TimeUnit.SECONDS)).isTrue();
                    return res;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(updateHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Integer> adjustWaitFuture = pool.submit(() -> {
                adjustThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    InventoryAdjustmentRequestDTO adj = new InventoryAdjustmentRequestDTO();
                    adj.setQuantityChanged(4);
                    adj.setMovementType("RESTOCK");
                    adj.setReason("Post update restock");
                    adjustStarted.countDown();
                    return inventoryService.adjustStock(listingId, adj).getNewStock();
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(adjustStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(adjustThreadRef.get(), 1000);
            assertThat(adjustWaitFuture.isDone()).isFalse();
            releaseUpdate.countDown();

            updateHoldFuture.get(15, TimeUnit.SECONDS);
            assertThat(adjustWaitFuture.get(15, TimeUnit.SECONDS)).isEqualTo(34);

            VendorListing finalListing = vendorListingRepository.findById(listingId).orElseThrow();
            assertThat(finalListing.getStockQuantity()).isEqualTo(34);
            assertThat(finalListing.getPrice()).isEqualByComparingTo("155.00");

            List<InventoryMovement> movements = loadMovementsNewestFirst(listingId);
            assertThat(movements).hasSize(4);
            assertThat(movements.get(0).getPreviousStock()).isEqualTo(30);
            assertThat(movements.get(0).getQuantityChanged()).isEqualTo(4);
            assertThat(movements.get(0).getNewStock()).isEqualTo(34);
            assertThat(movements.get(1).getPreviousStock()).isEqualTo(15);
            assertThat(movements.get(1).getQuantityChanged()).isEqualTo(15);
            assertThat(movements.get(1).getNewStock()).isEqualTo(30);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentCheckoutAndProductUpdateWithOmittedStockPreserveCheckoutDeduction() throws Exception {
        authenticate(admin, "ADMIN");
        ProductResponseDTO created = productService.createProduct(
                buildProductReq("I2 Grape", new BigDecimal("100.00"), 10, marketOne.getId(), false));
        SecurityContextHolder.clearContext();
        Long productId = created.getId();
        Long listingId = created.getVendors().get(0).getId();

        authenticate(customer, "CUSTOMER");
        CartItemRequestDTO addItem = new CartItemRequestDTO();
        addItem.setVendorListingId(listingId);
        addItem.setQuantity(3);
        cartService.addItem(addItem);
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch checkoutHoldsLock = new CountDownLatch(1);
            CountDownLatch updateStarted = new CountDownLatch(1);
            CountDownLatch releaseCheckout = new CountDownLatch(1);
            AtomicReference<Thread> updateThreadRef = new AtomicReference<>();

            Future<OrderResponseDTO> checkoutFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(customer, "CUSTOMER");
                try {
                    OrderRequestDTO req = new OrderRequestDTO();
                    req.setAddressId(customerAddress.getId());
                    req.setPaymentMethod("COD");
                    OrderResponseDTO placed = orderService.placeOrder(req); // 10 -> 7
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

            Future<ProductResponseDTO> updateFuture = pool.submit(() -> {
                updateThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    updateStarted.countDown();
                    // Price/name update omits stockQuantity -> must preserve checkout's 7
                    return productService.updateProduct(
                            productId, buildProductReq("I2 Black Grape", new BigDecimal("110.00"), null, marketOne.getId(), false));
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(updateStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(updateThreadRef.get(), 1000);
            assertThat(updateFuture.isDone()).isFalse();
            releaseCheckout.countDown();

            checkoutFuture.get(15, TimeUnit.SECONDS);
            ProductResponseDTO updated = updateFuture.get(15, TimeUnit.SECONDS);
            assertThat(updated.getStockQuantity()).isEqualTo(7);

            VendorListing persisted = vendorListingRepository.findById(listingId).orElseThrow();
            assertThat(persisted.getStockQuantity()).isEqualTo(7);
            assertThat(persisted.getPrice()).isEqualByComparingTo("110.00");

            List<InventoryMovement> movements = loadMovementsNewestFirst(listingId);
            assertThat(movements).hasSize(2);
            assertThat(movements.get(0).getMovementType()).isEqualTo("ORDER_DEDUCTION");
            assertThat(movements.get(0).getPreviousStock()).isEqualTo(10);
            assertThat(movements.get(0).getQuantityChanged()).isEqualTo(-3);
            assertThat(movements.get(0).getNewStock()).isEqualTo(7);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void multiMarketProductUpdateLocksInAscendingVendorListingIdOrder() throws Exception {
        // Create listing for marketTwo BEFORE marketOne so listingTwo.id < listingOne.id (opposite market ID order)
        authenticate(admin, "ADMIN");
        ProductResponseDTO created = productService.createProduct(
                buildProductReq("I2 Banana", new BigDecimal("50.00"), 10, marketTwo.getId(), false));
        Long productId = created.getId();
        Long lowerListingId = created.getVendors().get(0).getId();

        VendorListingRequestDTO secondMarketReq = new VendorListingRequestDTO();
        secondMarketReq.setProductId(productId);
        secondMarketReq.setSupplierId(supplier.getId());
        secondMarketReq.setMarketId(marketOne.getId());
        secondMarketReq.setPrice(new BigDecimal("50.00"));
        secondMarketReq.setUnit("1 kg");
        secondMarketReq.setStockQuantity(20);
        Long higherListingId = vendorListingService.createListing(secondMarketReq).getId();
        SecurityContextHolder.clearContext();

        assertThat(lowerListingId).isLessThan(higherListingId);

        List<Long> resolvedOrder = vendorListingRepository.findIdsByProductIdAndSupplierIdAndMarketIdInOrderByIdAsc(
                productId, supplier.getId(), List.of(marketOne.getId(), marketTwo.getId()));
        assertThat(resolvedOrder).containsExactly(lowerListingId, higherListingId);

        // Hold lock on lowerListingId (marketTwo); applyToAllMarkets=true update must block immediately before locking higherListingId
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch holdsLowerLock = new CountDownLatch(1);
            CountDownLatch updateStarted = new CountDownLatch(1);
            CountDownLatch releaseLowerLock = new CountDownLatch(1);
            AtomicReference<Thread> updateThreadRef = new AtomicReference<>();

            Future<Integer> holderFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                VendorListing lockedLower = vendorListingRepository.findByIdForUpdate(lowerListingId).orElseThrow();
                holdsLowerLock.countDown();
                try {
                    assertThat(releaseLowerLock.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
                return lockedLower.getStockQuantity();
            }));

            assertThat(holdsLowerLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<ProductResponseDTO> updateAllFuture = pool.submit(() -> {
                updateThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    updateStarted.countDown();
                    return productService.updateProduct(
                            productId, buildProductReq("I2 Banana Updated", new BigDecimal("55.00"), 40, null, true));
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(updateStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(updateThreadRef.get(), 1000);
            assertThat(updateAllFuture.isDone()).isFalse();
            releaseLowerLock.countDown();

            holderFuture.get(15, TimeUnit.SECONDS);
            ProductResponseDTO result = updateAllFuture.get(15, TimeUnit.SECONDS);
            assertThat(result.getStockQuantity()).isEqualTo(80);
            assertThat(vendorListingRepository.findById(lowerListingId).orElseThrow().getStockQuantity()).isEqualTo(40);
            assertThat(vendorListingRepository.findById(higherListingId).orElseThrow().getStockQuantity()).isEqualTo(40);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void newListingCreationOnUpdateDuplicateProtectionAndRollbackRemainConsistent() {
        authenticate(admin, "ADMIN");
        // Create product in marketOne only (stock = 12)
        ProductResponseDTO created = productService.createProduct(
                buildProductReq("I2 Tomato", new BigDecimal("40.00"), 12, marketOne.getId(), false));
        Long productId = created.getId();
        Long marketOneListingId = created.getVendors().get(0).getId();

        // Update with applyToAllMarkets=true and omitted stockQuantity: preserves marketOne=12 and creates marketTwo=0
        ProductResponseDTO allMarketsOmitted = productService.updateProduct(
                productId, buildProductReq("I2 Tomato", new BigDecimal("42.00"), null, null, true));
        assertThat(allMarketsOmitted.getVendors()).hasSize(2);
        assertThat(vendorListingRepository.findById(marketOneListingId).orElseThrow().getStockQuantity()).isEqualTo(12);

        VendorListing marketTwoListing = vendorListingRepository
                .findByProductIdAndSupplierIdAndMarketId(productId, supplier.getId(), marketTwo.getId())
                .orElseThrow();
        assertThat(marketTwoListing.getStockQuantity()).isEqualTo(0);

        // Duplicate listing creation still throws 409 Conflict
        VendorListingRequestDTO dupReq = new VendorListingRequestDTO();
        dupReq.setProductId(productId);
        dupReq.setSupplierId(supplier.getId());
        dupReq.setMarketId(marketOne.getId());
        dupReq.setPrice(new BigDecimal("45.00"));
        dupReq.setUnit("1 kg");
        dupReq.setStockQuantity(5);
        assertThatThrownBy(() -> vendorListingService.createListing(dupReq))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        // Transaction rollback leaves stock and InventoryMovement consistent
        writeTxTemplate.executeWithoutResult(status -> {
            productService.updateProduct(
                    productId, buildProductReq("I2 Tomato RolledBack", new BigDecimal("99.00"), 99, marketOne.getId(), false));
            status.setRollbackOnly();
        });

        VendorListing afterRollback = vendorListingRepository.findById(marketOneListingId).orElseThrow();
        assertThat(afterRollback.getStockQuantity()).isEqualTo(12);
        assertThat(afterRollback.getPrice()).isEqualByComparingTo("42.00");
        assertThat(inventoryMovementRepository.findByVendorListingIdWithDetails(marketOneListingId)).hasSize(1);
    }

    private List<InventoryMovement> loadMovementsNewestFirst(Long listingId) {
        return inventoryMovementRepository.findByVendorListingIdWithDetails(listingId).stream()
                .sorted(Comparator.comparing(InventoryMovement::getId).reversed())
                .toList();
    }

    private ProductRequestDTO buildProductReq(
            String name,
            BigDecimal price,
            Integer stockQuantity,
            Long marketId,
            boolean applyToAllMarkets) {
        ProductRequestDTO req = new ProductRequestDTO();
        req.setName(name);
        req.setCategoryId(category.getId());
        req.setPrice(price);
        req.setUnit("1 kg");
        req.setStockQuantity(stockQuantity);
        req.setSupplierId(supplier.getId());
        req.setMarketId(marketId);
        req.setApplyToAllMarkets(applyToAllMarkets);
        req.setActive(true);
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

    private Market createMarket(String code, String name, String pincode) {
        Market m = new Market();
        m.setCode(code);
        m.setName(name);
        m.setLabel(name);
        m.setHubName(name + " Hub");
        m.setCity(name);
        m.setState("State");
        m.setPincode(pincode);
        m.setActive(true);
        return marketRepository.save(m);
    }

    private User createUser(String name, String email, String mobile, Market market, String roleName) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setMobile(mobile);
        u.setPassword(passwordEncoder.encode("FreshUser12"));
        u.setPreferredMarket(market);
        u.setStatus("ACTIVE");
        u = userRepository.save(u);

        Role r = roleRepository.findByNameIgnoreCase(roleName).orElseGet(() -> {
            Role nr = new Role();
            nr.setName(roleName);
            return roleRepository.save(nr);
        });
        UserRole ur = new UserRole();
        ur.setId(new UserRoleId(u.getId(), r.getId()));
        ur.setUser(u);
        ur.setRole(r);
        userRoleRepository.save(ur);
        return u;
    }

    private Address createAddress(User user) {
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
