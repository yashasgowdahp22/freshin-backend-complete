package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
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
import com.freshin.backend.dto.requestDTO.CartItemUpdateRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderRequestDTO;
import com.freshin.backend.dto.responseDTO.CartResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.entity.Address;
import com.freshin.backend.entity.Cart;
import com.freshin.backend.entity.CartItem;
import com.freshin.backend.entity.Category;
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
import com.freshin.backend.repository.InventoryMovementRepository;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.OrderDeliveryRepository;
import com.freshin.backend.repository.OrderItemRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.OrderStatusHistoryRepository;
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
class CartConcurrencyIntegrationTest {

    @Autowired
    private CartService cartService;
    @Autowired
    private OrderService orderService;
    @Autowired
    private CartRepository cartRepository;
    @Autowired
    private CartItemRepository cartItemRepository;
    @Autowired
    private VendorListingRepository vendorListingRepository;
    @Autowired
    private MarketRepository marketRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private SupplierRepository supplierRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRoleRepository userRoleRepository;
    @Autowired
    private AddressRepository addressRepository;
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
    private InventoryMovementRepository inventoryMovementRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private TransactionTemplate baseTransactionTemplate;

    private TransactionTemplate writeTxTemplate;
    private Market hydMarket;
    private Market blrMarket;
    private VendorListing hydListing;
    private VendorListing blrListing;
    private User customer;
    private Address customerAddress;

    @BeforeEach
    void setUp() {
        writeTxTemplate = new TransactionTemplate(baseTransactionTemplate.getTransactionManager());
        writeTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        writeTxTemplate.setReadOnly(false);

        hydMarket = createMarket("CCART1", "Hyderabad", "Hyderabad, Telangana", "500009");
        blrMarket = createMarket("CCART2", "Bengaluru", "Bengaluru, Karnataka", "560002");

        Category category = new Category();
        category.setName("Cart Concurrency Produce");
        category.setEnabled(true);
        category = categoryRepository.save(category);

        Product product = new Product();
        product.setName("Concurrency Apple");
        product.setCategory(category);
        product.setOrganic(true);
        product.setActive(true);
        product = productRepository.save(product);

        Supplier supplier = new Supplier();
        supplier.setName("Cart Farms");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        hydListing = createListing(product, supplier, hydMarket, "120.00", 10);
        blrListing = createListing(product, supplier, blrMarket, "135.00", 10);

        customer = createCustomer("Cart User", "cart.conc@fresh.in", "9876521001", hydMarket);
        customerAddress = createAddress(customer);
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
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
    void concurrentIncrementsOfExistingCartItemDoNotLoseUpdates() throws Exception {
        // Seed initial cart with qty = 2
        authenticate(customer);
        cartService.addItem(addRequest(hydListing.getId(), 2));
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Callable<CartOutcome> add1 = () -> executeAdd(customer, hydListing.getId(), 1, ready, start);
            Callable<CartOutcome> add2 = () -> executeAdd(customer, hydListing.getId(), 2, ready, start);

            Future<CartOutcome> f1 = pool.submit(add1);
            Future<CartOutcome> f2 = pool.submit(add2);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            CartOutcome o1 = f1.get(15, TimeUnit.SECONDS);
            CartOutcome o2 = f2.get(15, TimeUnit.SECONDS);
            assertThat(o1.succeeded()).isTrue();
            assertThat(o2.succeeded()).isTrue();

            Cart finalCart = cartRepository.findByUserIdWithItems(customer.getId()).orElseThrow();
            assertThat(finalCart.getItems()).hasSize(1);
            assertThat(finalCart.getItems().get(0).getQuantity()).isEqualTo(5);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentIncrementsEnforceStockCeilingWithoutOversellingCartQuantity() throws Exception {
        hydListing.setStockQuantity(4);
        vendorListingRepository.save(hydListing);

        authenticate(customer);
        cartService.addItem(addRequest(hydListing.getId(), 2));
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<CartOutcome> f1 = pool.submit(() -> executeAdd(customer, hydListing.getId(), 2, ready, start));
            Future<CartOutcome> f2 = pool.submit(() -> executeAdd(customer, hydListing.getId(), 2, ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<CartOutcome> outcomes = List.of(f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS));
            List<CartOutcome> successes = outcomes.stream().filter(CartOutcome::succeeded).toList();
            List<CartOutcome> failures = outcomes.stream().filter(o -> !o.succeeded()).toList();

            assertThat(successes).hasSize(1);
            assertThat(failures).hasSize(1);
            assertThat(failures.get(0).status()).isEqualTo(HttpStatus.BAD_REQUEST.value());
            assertThat(failures.get(0).reason()).contains("exceeds available stock");

            Cart finalCart = cartRepository.findByUserIdWithItems(customer.getId()).orElseThrow();
            assertThat(finalCart.getItems()).hasSize(1);
            assertThat(finalCart.getItems().get(0).getQuantity()).isEqualTo(4);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentInsertionsOfSameListingSucceedWithoutDuplicateKey409() throws Exception {
        // Ensure Cart row exists with 0 items
        authenticate(customer);
        cartService.getMyCart();
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<CartOutcome> f1 = pool.submit(() -> executeAdd(customer, hydListing.getId(), 2, ready, start));
            Future<CartOutcome> f2 = pool.submit(() -> executeAdd(customer, hydListing.getId(), 3, ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            CartOutcome o1 = f1.get(15, TimeUnit.SECONDS);
            CartOutcome o2 = f2.get(15, TimeUnit.SECONDS);
            assertThat(o1.succeeded()).isTrue();
            assertThat(o2.succeeded()).isTrue();

            Cart finalCart = cartRepository.findByUserIdWithItems(customer.getId()).orElseThrow();
            assertThat(finalCart.getItems()).hasSize(1);
            assertThat(finalCart.getItems().get(0).getQuantity()).isEqualTo(5);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentAdditionsFromDifferentMarketsEnforceSingleMarketRule() throws Exception {
        authenticate(customer);
        cartService.getMyCart();
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<CartOutcome> fHyd = pool.submit(() -> executeAdd(customer, hydListing.getId(), 2, ready, start));
            Future<CartOutcome> fBlr = pool.submit(() -> executeAdd(customer, blrListing.getId(), 2, ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<CartOutcome> outcomes = List.of(fHyd.get(15, TimeUnit.SECONDS), fBlr.get(15, TimeUnit.SECONDS));
            List<CartOutcome> successes = outcomes.stream().filter(CartOutcome::succeeded).toList();
            List<CartOutcome> failures = outcomes.stream().filter(o -> !o.succeeded()).toList();

            assertThat(successes).hasSize(1);
            assertThat(failures).hasSize(1);
            assertThat(failures.get(0).status()).isEqualTo(HttpStatus.CONFLICT.value());
            assertThat(failures.get(0).reason()).contains("Clear your cart before adding items from another market");

            Cart finalCart = cartRepository.findByUserIdWithItems(customer.getId()).orElseThrow();
            assertThat(finalCart.getItems()).hasSize(1);
            long distinctMarkets = finalCart.getItems().stream()
                    .map(ci -> ci.getVendorListing().getMarket().getId())
                    .distinct()
                    .count();
            assertThat(distinctMarkets).isEqualTo(1L);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void updateItemQuantityWaitsBehindCheckoutAndReturnsClean404OnceCleared() throws Exception {
        authenticate(customer);
        CartResponseDTO seeded = cartService.addItem(addRequest(hydListing.getId(), 2));
        Long itemId = seeded.getItems().get(0).getId();
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch checkoutHoldsLock = new CountDownLatch(1);
            CountDownLatch updateStarted = new CountDownLatch(1);
            CountDownLatch releaseCheckout = new CountDownLatch(1);
            AtomicReference<Thread> updateThreadRef = new AtomicReference<>();

            Future<OrderResponseDTO> checkoutFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(customer);
                try {
                    OrderResponseDTO order = orderService.placeOrder(codOrderRequest(customerAddress.getId()));
                    checkoutHoldsLock.countDown();
                    assertThat(releaseCheckout.await(10, TimeUnit.SECONDS)).isTrue();
                    return order;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(checkoutHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<CartOutcome> updateFuture = pool.submit(() -> {
                updateThreadRef.set(Thread.currentThread());
                authenticate(customer);
                try {
                    CartItemUpdateRequestDTO req = new CartItemUpdateRequestDTO();
                    req.setQuantity(5);
                    updateStarted.countDown();
                    CartResponseDTO dto = cartService.updateItemQuantity(itemId, req);
                    return new CartOutcome(true, dto, HttpStatus.OK.value(), null);
                } catch (ResponseStatusException ex) {
                    return new CartOutcome(false, null, ex.getStatusCode().value(), ex.getReason());
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(updateStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(updateThreadRef.get(), 1000);
            assertThat(updateFuture.isDone()).isFalse();
            releaseCheckout.countDown();

            OrderResponseDTO order = checkoutFuture.get(15, TimeUnit.SECONDS);
            CartOutcome updateOutcome = updateFuture.get(15, TimeUnit.SECONDS);

            assertThat(orderItemRepository.findByOrderId(order.getId()).get(0).getQuantity()).isEqualTo(2);
            assertThat(updateOutcome.succeeded()).isFalse();
            assertThat(updateOutcome.status()).isEqualTo(HttpStatus.NOT_FOUND.value());
            assertThat(updateOutcome.reason()).isEqualTo("Cart item not found");
            assertThat(vendorListingRepository.findById(hydListing.getId()).orElseThrow().getStockQuantity()).isEqualTo(8);
            assertThat(cartRepository.findByUserIdWithItems(customer.getId()).orElseThrow().getItems()).isEmpty();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void checkoutWaitsBehindUpdateItemQuantityAndUsesUpdatedQuantity() throws Exception {
        authenticate(customer);
        CartResponseDTO seeded = cartService.addItem(addRequest(hydListing.getId(), 2));
        Long itemId = seeded.getItems().get(0).getId();
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch updateHoldsLock = new CountDownLatch(1);
            CountDownLatch checkoutStarted = new CountDownLatch(1);
            CountDownLatch releaseUpdate = new CountDownLatch(1);
            AtomicReference<Thread> checkoutThreadRef = new AtomicReference<>();

            Future<CartResponseDTO> updateFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(customer);
                try {
                    CartItemUpdateRequestDTO req = new CartItemUpdateRequestDTO();
                    req.setQuantity(4);
                    CartResponseDTO updated = cartService.updateItemQuantity(itemId, req);
                    updateHoldsLock.countDown();
                    assertThat(releaseUpdate.await(10, TimeUnit.SECONDS)).isTrue();
                    return updated;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(updateHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<OrderResponseDTO> checkoutFuture = pool.submit(() -> {
                checkoutThreadRef.set(Thread.currentThread());
                authenticate(customer);
                try {
                    checkoutStarted.countDown();
                    return orderService.placeOrder(codOrderRequest(customerAddress.getId()));
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(checkoutStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(checkoutThreadRef.get(), 1000);
            assertThat(checkoutFuture.isDone()).isFalse();
            releaseUpdate.countDown();

            updateFuture.get(15, TimeUnit.SECONDS);
            OrderResponseDTO order = checkoutFuture.get(15, TimeUnit.SECONDS);

            assertThat(orderItemRepository.findByOrderId(order.getId()).get(0).getQuantity()).isEqualTo(4);
            assertThat(vendorListingRepository.findById(hydListing.getId()).orElseThrow().getStockQuantity()).isEqualTo(6);
            assertThat(cartRepository.findByUserIdWithItems(customer.getId()).orElseThrow().getItems()).isEmpty();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void removeItemAndClearCartRaceCleanlyAgainstCheckout() throws Exception {
        // Part A: removeItem locks first -> checkout sees empty cart cleanly (400)
        authenticate(customer);
        Long itemId = cartService.addItem(addRequest(hydListing.getId(), 2)).getItems().get(0).getId();
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch removeHoldsLock = new CountDownLatch(1);
            CountDownLatch checkoutStarted = new CountDownLatch(1);
            CountDownLatch releaseRemove = new CountDownLatch(1);
            AtomicReference<Thread> checkoutThreadRef = new AtomicReference<>();

            Future<CartResponseDTO> removeFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(customer);
                try {
                    CartResponseDTO dto = cartService.removeItem(itemId);
                    removeHoldsLock.countDown();
                    assertThat(releaseRemove.await(10, TimeUnit.SECONDS)).isTrue();
                    return dto;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(removeHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();
            Future<Throwable> checkoutErrFuture = pool.submit(() -> {
                checkoutThreadRef.set(Thread.currentThread());
                authenticate(customer);
                try {
                    checkoutStarted.countDown();
                    orderService.placeOrder(codOrderRequest(customerAddress.getId()));
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(checkoutStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(checkoutThreadRef.get(), 1000);
            assertThat(checkoutErrFuture.isDone()).isFalse();
            releaseRemove.countDown();

            removeFuture.get(15, TimeUnit.SECONDS);
            Throwable checkoutErr = checkoutErrFuture.get(15, TimeUnit.SECONDS);
            assertThat(checkoutErr).isInstanceOf(ResponseStatusException.class);
            assertThat(((ResponseStatusException) checkoutErr).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(((ResponseStatusException) checkoutErr).getReason()).isEqualTo("Your cart is empty");

            // Part B: checkout locks first -> clearCart blocks and succeeds cleanly afterwards
            authenticate(customer);
            cartService.addItem(addRequest(hydListing.getId(), 2));
            SecurityContextHolder.clearContext();

            CountDownLatch checkoutHoldsLock = new CountDownLatch(1);
            CountDownLatch clearStarted = new CountDownLatch(1);
            CountDownLatch releaseCheckout = new CountDownLatch(1);
            AtomicReference<Thread> clearThreadRef = new AtomicReference<>();

            Future<OrderResponseDTO> checkoutFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(customer);
                try {
                    OrderResponseDTO order = orderService.placeOrder(codOrderRequest(customerAddress.getId()));
                    checkoutHoldsLock.countDown();
                    assertThat(releaseCheckout.await(10, TimeUnit.SECONDS)).isTrue();
                    return order;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(checkoutHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();
            Future<CartResponseDTO> clearFuture = pool.submit(() -> {
                clearThreadRef.set(Thread.currentThread());
                authenticate(customer);
                try {
                    clearStarted.countDown();
                    return cartService.clearCart();
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(clearStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(clearThreadRef.get(), 1000);
            assertThat(clearFuture.isDone()).isFalse();
            releaseCheckout.countDown();

            OrderResponseDTO placed = checkoutFuture.get(15, TimeUnit.SECONDS);
            CartResponseDTO cleared = clearFuture.get(15, TimeUnit.SECONDS);
            assertThat(cleared.getItems()).isEmpty();
            assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(customer.getId()))
                    .hasSize(1)
                    .extracting(o -> o.getId())
                    .containsExactly(placed.getId());
            assertThat(vendorListingRepository.findById(hydListing.getId()).orElseThrow().getStockQuantity()).isEqualTo(8);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentClearCartFirstCausesCheckoutToSeeEmptyCart() throws Exception {
        authenticate(customer);
        cartService.addItem(addRequest(hydListing.getId(), 3));
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch clearHoldsLock = new CountDownLatch(1);
            CountDownLatch checkoutStarted = new CountDownLatch(1);
            CountDownLatch releaseClear = new CountDownLatch(1);
            AtomicReference<Thread> checkoutThreadRef = new AtomicReference<>();

            Future<CartResponseDTO> clearFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(customer);
                try {
                    CartResponseDTO dto = cartService.clearCart();
                    clearHoldsLock.countDown();
                    assertThat(releaseClear.await(10, TimeUnit.SECONDS)).isTrue();
                    return dto;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(clearHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();
            Future<Throwable> checkoutErrFuture = pool.submit(() -> {
                checkoutThreadRef.set(Thread.currentThread());
                authenticate(customer);
                try {
                    checkoutStarted.countDown();
                    orderService.placeOrder(codOrderRequest(customerAddress.getId()));
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(checkoutStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(checkoutThreadRef.get(), 1000);
            assertThat(checkoutErrFuture.isDone()).isFalse();
            releaseClear.countDown();

            CartResponseDTO cleared = clearFuture.get(15, TimeUnit.SECONDS);
            Throwable checkoutErr = checkoutErrFuture.get(15, TimeUnit.SECONDS);
            assertThat(cleared.getItems()).isEmpty();
            assertThat(checkoutErr).isInstanceOf(ResponseStatusException.class);
            assertThat(((ResponseStatusException) checkoutErr).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(((ResponseStatusException) checkoutErr).getReason()).isEqualTo("Your cart is empty");
            assertThat(orderRepository.findByUserIdOrderByCreatedAtDesc(customer.getId())).isEmpty();
            assertThat(vendorListingRepository.findById(hydListing.getId()).orElseThrow().getStockQuantity()).isEqualTo(10);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentInitialGetMyCartCreatesOnlyOneCartAndRecoversFromUniqueRace() throws Exception {
        assertThat(cartRepository.findByUserId(customer.getId())).isEmpty();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Callable<CartResponseDTO> task = () -> {
                authenticate(customer);
                try {
                    ready.countDown();
                    assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                    return cartService.getMyCart();
                } finally {
                    SecurityContextHolder.clearContext();
                }
            };
            Future<CartResponseDTO> f1 = pool.submit(task);
            Future<CartResponseDTO> f2 = pool.submit(task);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            CartResponseDTO r1 = f1.get(15, TimeUnit.SECONDS);
            CartResponseDTO r2 = f2.get(15, TimeUnit.SECONDS);
            assertThat(r1.getId()).isNotNull();
            assertThat(r2.getId()).isEqualTo(r1.getId());
            assertThat(cartRepository.findByUserId(customer.getId())).isPresent();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentInitialAddItemForUserWithoutCartCreatesOneCartAndAccumulatesBothItems() throws Exception {
        assertThat(cartRepository.findByUserId(customer.getId())).isEmpty();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<CartOutcome> f1 = pool.submit(() -> executeAdd(customer, hydListing.getId(), 2, ready, start));
            Future<CartOutcome> f2 = pool.submit(() -> executeAdd(customer, hydListing.getId(), 3, ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            CartOutcome o1 = f1.get(15, TimeUnit.SECONDS);
            CartOutcome o2 = f2.get(15, TimeUnit.SECONDS);
            assertThat(o1.succeeded()).isTrue();
            assertThat(o2.succeeded()).isTrue();
            assertThat(o1.dto().getId()).isEqualTo(o2.dto().getId());

            Cart persisted = cartRepository.findByUserIdWithItems(customer.getId()).orElseThrow();
            assertThat(persisted.getItems()).hasSize(1);
            assertThat(persisted.getItems().get(0).getQuantity()).isEqualTo(5);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void outerTransactionWithUncommittedUserJoinsCleanlyViaRequiredPropagation() {
        CartResponseDTO result = writeTxTemplate.execute(status -> {
            User uncommittedUser = createCustomer(
                    "Uncommitted User", "uncommitted.cart@fresh.in", "9876521099", hydMarket);
            authenticate(uncommittedUser);
            try {
                CartResponseDTO added = cartService.addItem(addRequest(hydListing.getId(), 2));
                CartResponseDTO fetched = cartService.getMyCart();
                assertThat(fetched.getId()).isEqualTo(added.getId());
                assertThat(fetched.getTotalItems()).isEqualTo(2);
                return added;
            } finally {
                SecurityContextHolder.clearContext();
            }
        });

        assertThat(result).isNotNull();
        assertThat(result.getTotalItems()).isEqualTo(2);
    }

    private CartOutcome executeAdd(
            User targetUser,
            Long listingId,
            int quantity,
            CountDownLatch ready,
            CountDownLatch start) throws Exception {
        authenticate(targetUser);
        try {
            ready.countDown();
            assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
            CartResponseDTO dto = cartService.addItem(addRequest(listingId, quantity));
            return new CartOutcome(true, dto, HttpStatus.CREATED.value(), null);
        } catch (ResponseStatusException ex) {
            return new CartOutcome(false, null, ex.getStatusCode().value(), ex.getReason());
        } catch (RuntimeException ex) {
            return new CartOutcome(false, null, null, ex.getMessage());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private record CartOutcome(boolean succeeded, CartResponseDTO dto, Integer status, String reason) {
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

    private CartItemRequestDTO addRequest(Long listingId, int quantity) {
        CartItemRequestDTO req = new CartItemRequestDTO();
        req.setVendorListingId(listingId);
        req.setQuantity(quantity);
        return req;
    }

    private OrderRequestDTO codOrderRequest(Long addressId) {
        OrderRequestDTO req = new OrderRequestDTO();
        req.setAddressId(addressId);
        req.setPaymentMethod("COD");
        return req;
    }

    private Market createMarket(String code, String name, String label, String pincode) {
        Market m = new Market();
        m.setCode(code);
        m.setName(name);
        m.setLabel(label);
        m.setHubName(name + " Hub");
        m.setCity(name);
        m.setState("State");
        m.setPincode(pincode);
        m.setActive(true);
        return marketRepository.save(m);
    }

    private VendorListing createListing(Product product, Supplier supplier, Market market, String price, int stock) {
        VendorListing vl = new VendorListing();
        vl.setProduct(product);
        vl.setSupplier(supplier);
        vl.setMarket(market);
        vl.setPrice(new BigDecimal(price));
        vl.setUnit("1 kg");
        vl.setStockQuantity(stock);
        vl.setAvailable(true);
        return vendorListingRepository.save(vl);
    }

    private User createCustomer(String name, String email, String mobile, Market market) {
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

    private void authenticate(User user) {
        CustomUserDetails details = new CustomUserDetails(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getMobile(),
                user.getPassword(),
                "ACTIVE",
                user.getTokenVersion(),
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }
}
