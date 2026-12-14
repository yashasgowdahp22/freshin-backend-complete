package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import com.freshin.backend.dto.requestDTO.InventoryAdjustmentRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderRequestDTO;
import com.freshin.backend.dto.requestDTO.ProductRequestDTO;
import com.freshin.backend.dto.requestDTO.VendorListingRequestDTO;
import com.freshin.backend.dto.requestDTO.WishlistRequestDTO;
import com.freshin.backend.dto.responseDTO.CartResponseDTO;
import com.freshin.backend.dto.responseDTO.InventoryMovementResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.dto.responseDTO.ProductResponseDTO;
import com.freshin.backend.dto.responseDTO.VendorListingResponseDTO;
import com.freshin.backend.dto.responseDTO.WishlistResponseDTO;
import com.freshin.backend.entity.Address;
import com.freshin.backend.entity.Cart;
import com.freshin.backend.entity.Category;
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
import com.freshin.backend.repository.WishlistRepository;
import com.freshin.backend.security.CustomUserDetails;

@SpringBootTest
@ActiveProfiles("test")
class ProductAndListingDeletionConcurrencyIntegrationTest {

    @Autowired
    private ProductService productService;
    @Autowired
    private VendorListingService vendorListingService;
    @Autowired
    private InventoryService inventoryService;
    @Autowired
    private CartService cartService;
    @Autowired
    private WishlistService wishlistService;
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
    private WishlistRepository wishlistRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private OrderItemRepository orderItemRepository;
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
    private Supplier supplierOne;
    private Supplier supplierTwo;
    private User admin;
    private User customerOne;
    private User customerTwo;
    private Address customerOneAddress;

    @BeforeEach
    void setUp() {
        writeTxTemplate = new TransactionTemplate(baseTransactionTemplate.getTransactionManager());
        writeTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        writeTxTemplate.setReadOnly(false);

        marketOne = createMarket("I3M1", "Hyderabad", "500009");
        marketTwo = createMarket("I3M2", "Bengaluru", "560002");

        category = new Category();
        category.setName("I3 Fresh Produce");
        category.setEnabled(true);
        category = categoryRepository.save(category);

        supplierOne = createSupplier("I3 Orchards One");
        supplierTwo = createSupplier("I3 Orchards Two");

        admin = createUser("I3 Admin", "i3.admin@fresh.in", "9876543001", marketOne, "ADMIN");
        customerOne = createUser("I3 Customer One", "i3.cust1@fresh.in", "9876543002", marketOne, "CUSTOMER");
        customerTwo = createUser("I3 Customer Two", "i3.cust2@fresh.in", "9876543003", marketOne, "CUSTOMER");
        customerOneAddress = createAddress(customerOne);
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        paymentAttemptRepository.deleteAll();
        paymentRepository.deleteAll();
        orderDeliveryRepository.deleteAll();
        orderStatusHistoryRepository.deleteAll();
        orderRepository.deleteAll();
        wishlistRepository.deleteAll();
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
    void deleteListingAndDeleteProductCleanUpCartWishlistAndMovementsAndRejectOrderedOrMissingTargets() {
        authenticate(admin, "ADMIN");
        ProductResponseDTO productA = productService.createProduct(
                buildProductReq("I3 Mango", new BigDecimal("100.00"), 15, marketOne.getId(), false));
        Long productAId = productA.getId();
        Long listingAId = productA.getVendors().get(0).getId();

        // Add to customer carts and wishlist
        authenticate(customerOne, "CUSTOMER");
        cartService.addItem(addListingReq(listingAId, 2));
        wishlistService.addToWishlist(wishlistReq(productAId));
        authenticate(customerTwo, "CUSTOMER");
        cartService.addItem(addListingReq(listingAId, 1));
        wishlistService.addToWishlist(wishlistReq(productAId));

        // Listing deletion cleans up CartItems & InventoryMovements while preserving Product & Wishlist
        authenticate(admin, "ADMIN");
        vendorListingService.deleteListing(listingAId);
        assertThat(vendorListingRepository.findById(listingAId)).isEmpty();
        assertThat(cartItemRepository.existsByVendorListingId(listingAId)).isFalse();
        assertThat(inventoryMovementRepository.findAll()).isEmpty();
        assertThat(productRepository.findById(productAId)).isPresent();
        assertThat(wishlistRepository.count()).isEqualTo(2L);

        // Recreate listing, add to cart again, and verify product deletion cleans up all related records
        VendorListingResponseDTO recreated = vendorListingService.createListing(
                buildListingReq(productAId, supplierOne.getId(), marketOne.getId(), new BigDecimal("110.00"), 10));
        Long recreatedId = recreated.getId();
        authenticate(customerOne, "CUSTOMER");
        cartService.addItem(addListingReq(recreatedId, 3));

        authenticate(admin, "ADMIN");
        productService.deleteProduct(productAId);
        assertThat(productRepository.findById(productAId)).isEmpty();
        assertThat(vendorListingRepository.findByProductId(productAId)).isEmpty();
        assertThat(cartItemRepository.existsByProductId(productAId)).isFalse();
        assertThat(wishlistRepository.count()).isZero();
        assertThat(inventoryMovementRepository.findAll()).isEmpty();

        // Nonexistent listing / product -> 404
        assertThatThrownBy(() -> vendorListingService.deleteListing(999999L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> productService.deleteProduct(999999L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));

        // Ordered product / listing -> 409
        ProductResponseDTO orderedProduct = productService.createProduct(
                buildProductReq("I3 Ordered Guava", new BigDecimal("70.00"), 10, marketOne.getId(), false));
        Long orderedProductId = orderedProduct.getId();
        Long orderedListingId = orderedProduct.getVendors().get(0).getId();

        authenticate(customerOne, "CUSTOMER");
        cartService.addItem(addListingReq(orderedListingId, 2));
        orderService.placeOrder(codOrderReq(customerOneAddress.getId()));

        authenticate(admin, "ADMIN");
        assertThatThrownBy(() -> vendorListingService.deleteListing(orderedListingId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertThatThrownBy(() -> productService.deleteProduct(orderedProductId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void checkoutFirstSerializesDeletionToClean409WithoutFkLeakOrMovementLoss() throws Exception {
        authenticate(admin, "ADMIN");
        ProductResponseDTO created = productService.createProduct(
                buildProductReq("I3 Checkout Race Apple", new BigDecimal("120.00"), 10, marketOne.getId(), false));
        Long listingId = created.getVendors().get(0).getId();
        Long productId = created.getId();

        authenticate(customerOne, "CUSTOMER");
        cartService.addItem(addListingReq(listingId, 2));
        SecurityContextHolder.clearContext();

        // Part A: Checkout holds locks first -> deleteListing blocks and then returns domain 409
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch checkoutHoldsLock = new CountDownLatch(1);
            CountDownLatch deleteStarted = new CountDownLatch(1);
            CountDownLatch releaseCheckout = new CountDownLatch(1);
            AtomicReference<Thread> deleteThreadRef = new AtomicReference<>();

            Future<OrderResponseDTO> checkoutFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(customerOne, "CUSTOMER");
                try {
                    OrderResponseDTO order = orderService.placeOrder(codOrderReq(customerOneAddress.getId()));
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

            Future<Throwable> deleteErrFuture = pool.submit(() -> {
                deleteThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    deleteStarted.countDown();
                    vendorListingService.deleteListing(listingId);
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(deleteStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(deleteThreadRef.get(), 1000);
            assertThat(deleteErrFuture.isDone()).isFalse();
            releaseCheckout.countDown();

            OrderResponseDTO order = checkoutFuture.get(15, TimeUnit.SECONDS);
            Throwable deleteErr = deleteErrFuture.get(15, TimeUnit.SECONDS);

            assertThat(orderItemRepository.findByOrderId(order.getId())).hasSize(1);
            assertThat(deleteErr).isInstanceOf(ResponseStatusException.class);
            assertThat(((ResponseStatusException) deleteErr).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(((ResponseStatusException) deleteErr).getReason()).contains("referenced by orders");
            assertThat(vendorListingRepository.findById(listingId)).isPresent();
            assertThat(inventoryMovementRepository.findByVendorListingIdWithDetails(listingId)).hasSize(2);

            // Part B: Fresh un-ordered product; checkout holds locks first -> deleteProduct blocks and then returns domain 409
            authenticate(admin, "ADMIN");
            ProductResponseDTO createdB = productService.createProduct(
                    buildProductReq("I3 Checkout Race Pear", new BigDecimal("110.00"), 10, marketOne.getId(), false));
            Long listingBId = createdB.getVendors().get(0).getId();
            Long productBId = createdB.getId();

            authenticate(customerOne, "CUSTOMER");
            cartService.addItem(addListingReq(listingBId, 1));
            SecurityContextHolder.clearContext();

            CountDownLatch checkout2HoldsLock = new CountDownLatch(1);
            CountDownLatch deleteProdStarted = new CountDownLatch(1);
            CountDownLatch releaseCheckout2 = new CountDownLatch(1);
            AtomicReference<Thread> deleteProdThreadRef = new AtomicReference<>();

            Future<OrderResponseDTO> checkout2Future = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(customerOne, "CUSTOMER");
                try {
                    OrderResponseDTO secondOrder = orderService.placeOrder(codOrderReq(customerOneAddress.getId()));
                    checkout2HoldsLock.countDown();
                    assertThat(releaseCheckout2.await(10, TimeUnit.SECONDS)).isTrue();
                    return secondOrder;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(checkout2HoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> deleteProdErrFuture = pool.submit(() -> {
                deleteProdThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    deleteProdStarted.countDown();
                    productService.deleteProduct(productBId);
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(deleteProdStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(deleteProdThreadRef.get(), 1000);
            assertThat(deleteProdErrFuture.isDone()).isFalse();
            releaseCheckout2.countDown();

            checkout2Future.get(15, TimeUnit.SECONDS);
            Throwable deleteProdErr = deleteProdErrFuture.get(15, TimeUnit.SECONDS);
            assertThat(deleteProdErr).isInstanceOf(ResponseStatusException.class);
            assertThat(((ResponseStatusException) deleteProdErr).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(((ResponseStatusException) deleteProdErr).getReason()).contains("existing order history");
            assertThat(productRepository.findById(productBId)).isPresent();
            assertThat(inventoryMovementRepository.findByVendorListingIdWithDetails(listingBId)).hasSize(2);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void deleteListingAndDeleteProductFirstCauseConcurrentCheckoutToFailCleanlyWith400() throws Exception {
        authenticate(admin, "ADMIN");
        ProductResponseDTO p1 = productService.createProduct(
                buildProductReq("I3 DeleteFirst Listing", new BigDecimal("90.00"), 10, marketOne.getId(), false));
        Long l1Id = p1.getVendors().get(0).getId();

        ProductResponseDTO p2 = productService.createProduct(
                buildProductReq("I3 DeleteFirst Product", new BigDecimal("95.00"), 10, marketOne.getId(), false));
        Long p2Id = p2.getId();
        Long l2Id = p2.getVendors().get(0).getId();

        authenticate(customerOne, "CUSTOMER");
        cartService.addItem(addListingReq(l1Id, 2));
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // Delete listing holds Cart lock -> checkout waits -> sees empty cart (400)
            Cart custOneCart = cartRepository.findByUserId(customerOne.getId()).orElseThrow();
            CountDownLatch deleteHoldsCartLock = new CountDownLatch(1);
            CountDownLatch checkoutStarted = new CountDownLatch(1);
            CountDownLatch releaseDelete = new CountDownLatch(1);
            AtomicReference<Thread> checkoutThreadRef = new AtomicReference<>();

            Future<Void> deleteFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(admin, "ADMIN");
                try {
                    cartRepository.findAllByIdInForUpdate(List.of(custOneCart.getId()));
                    deleteHoldsCartLock.countDown();
                    assertThat(releaseDelete.await(10, TimeUnit.SECONDS)).isTrue();
                    vendorListingService.deleteListing(l1Id);
                    return null;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(deleteHoldsCartLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> checkoutErrFuture = pool.submit(() -> {
                checkoutThreadRef.set(Thread.currentThread());
                authenticate(customerOne, "CUSTOMER");
                try {
                    checkoutStarted.countDown();
                    orderService.placeOrder(codOrderReq(customerOneAddress.getId()));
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
            releaseDelete.countDown();

            deleteFuture.get(15, TimeUnit.SECONDS);
            Throwable checkoutErr = checkoutErrFuture.get(15, TimeUnit.SECONDS);
            assertThat(checkoutErr).isInstanceOf(ResponseStatusException.class);
            assertThat(((ResponseStatusException) checkoutErr).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(vendorListingRepository.findById(l1Id)).isEmpty();

            // Delete product holds Cart lock -> checkout waits -> sees empty cart (400)
            authenticate(customerOne, "CUSTOMER");
            cartService.addItem(addListingReq(l2Id, 2));
            SecurityContextHolder.clearContext();

            CountDownLatch deleteProdHoldsCartLock = new CountDownLatch(1);
            CountDownLatch checkout2Started = new CountDownLatch(1);
            CountDownLatch releaseDeleteProd = new CountDownLatch(1);
            AtomicReference<Thread> checkout2ThreadRef = new AtomicReference<>();

            Future<Void> deleteProdFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(admin, "ADMIN");
                try {
                    cartRepository.findAllByIdInForUpdate(List.of(custOneCart.getId()));
                    deleteProdHoldsCartLock.countDown();
                    assertThat(releaseDeleteProd.await(10, TimeUnit.SECONDS)).isTrue();
                    productService.deleteProduct(p2Id);
                    return null;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(deleteProdHoldsCartLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> checkout2ErrFuture = pool.submit(() -> {
                checkout2ThreadRef.set(Thread.currentThread());
                authenticate(customerOne, "CUSTOMER");
                try {
                    checkout2Started.countDown();
                    orderService.placeOrder(codOrderReq(customerOneAddress.getId()));
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(checkout2Started.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(checkout2ThreadRef.get(), 1000);
            assertThat(checkout2ErrFuture.isDone()).isFalse();
            releaseDeleteProd.countDown();

            deleteProdFuture.get(15, TimeUnit.SECONDS);
            Throwable checkout2Err = checkout2ErrFuture.get(15, TimeUnit.SECONDS);
            assertThat(checkout2Err).isInstanceOf(ResponseStatusException.class);
            assertThat(((ResponseStatusException) checkout2Err).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(productRepository.findById(p2Id)).isEmpty();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentCrossCartAddItemTriggersOptionARetryAndDeletesCleanlyWhileBlockedAddItemGets404() throws Exception {
        authenticate(admin, "ADMIN");
        ProductResponseDTO product = productService.createProduct(
                buildProductReq("I3 CrossCart Berry", new BigDecimal("150.00"), 10, marketOne.getId(), false));
        Long listingId = product.getVendors().get(0).getId();

        // Seed customerOne's cart so deleteListing initially discovers only [cartOne]
        authenticate(customerOne, "CUSTOMER");
        cartService.addItem(addListingReq(listingId, 1));
        Cart cartOne = cartRepository.findByUserId(customerOne.getId()).orElseThrow();
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            // Part A: Hold lock on cartOne; start deleteListing (blocked at Cart 1 after reading cartIds=[cartOne]);
            // meanwhile customerTwo (a previously unaffected cart) adds the listing and commits;
            // release cartOne -> deleteListing detects customerTwo's CartItem via REQUIRES_NEW, retries, and cleans both!
            CountDownLatch holdsCartOne = new CountDownLatch(1);
            CountDownLatch deleteStarted = new CountDownLatch(1);
            CountDownLatch releaseCartOne = new CountDownLatch(1);
            AtomicReference<Thread> deleteThreadRef = new AtomicReference<>();

            Future<Void> cartOneHolder = pool.submit(() -> writeTxTemplate.execute(status -> {
                cartRepository.findByUserIdForUpdate(customerOne.getId()).orElseThrow();
                holdsCartOne.countDown();
                try {
                    assertThat(releaseCartOne.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
                return null;
            }));

            assertThat(holdsCartOne.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Void> deleteFuture = pool.submit(() -> {
                deleteThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    deleteStarted.countDown();
                    vendorListingService.deleteListing(listingId);
                    return null;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(deleteStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(deleteThreadRef.get(), 1000);
            assertThat(deleteFuture.isDone()).isFalse();

            // CustomerTwo adds listing while deleteListing is blocked on cartOne (before locking VendorListing)
            authenticate(customerTwo, "CUSTOMER");
            cartService.addItem(addListingReq(listingId, 2));
            SecurityContextHolder.clearContext();
            assertThat(cartItemRepository.existsByVendorListingIdAndCartIdNotIn(listingId, List.of(cartOne.getId())))
                    .isTrue();

            releaseCartOne.countDown();
            cartOneHolder.get(15, TimeUnit.SECONDS);
            deleteFuture.get(15, TimeUnit.SECONDS);

            assertThat(vendorListingRepository.findById(listingId)).isEmpty();
            assertThat(cartItemRepository.existsByVendorListingId(listingId)).isFalse();

            // Part B: Recreate listing; hold VendorListing lock in a transaction simulating deletion -> addItem (by listingId AND by productId) blocks and receives clean 404
            authenticate(admin, "ADMIN");
            Long listing2Id = vendorListingService.createListing(
                    buildListingReq(product.getId(), supplierOne.getId(), marketOne.getId(), new BigDecimal("155.00"), 10)).getId();
            SecurityContextHolder.clearContext();

            CountDownLatch holdsListingLock = new CountDownLatch(1);
            CountDownLatch addItemStarted = new CountDownLatch(1);
            CountDownLatch releaseListingLock = new CountDownLatch(1);
            AtomicReference<Thread> addItemThreadRef = new AtomicReference<>();

            Future<Void> deleteHolder = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(admin, "ADMIN");
                try {
                    vendorListingRepository.findByIdOnlyForUpdate(listing2Id).orElseThrow();
                    holdsListingLock.countDown();
                    assertThat(releaseListingLock.await(10, TimeUnit.SECONDS)).isTrue();
                    vendorListingService.deleteListing(listing2Id);
                    return null;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(holdsListingLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> addErrFuture = pool.submit(() -> {
                addItemThreadRef.set(Thread.currentThread());
                authenticate(customerOne, "CUSTOMER");
                try {
                    addItemStarted.countDown();
                    cartService.addItem(addListingReq(listing2Id, 1));
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(addItemStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(addItemThreadRef.get(), 1000);
            assertThat(addErrFuture.isDone()).isFalse();
            releaseListingLock.countDown();

            deleteHolder.get(15, TimeUnit.SECONDS);
            Throwable addErr = addErrFuture.get(15, TimeUnit.SECONDS);
            assertThat(addErr).isInstanceOf(ResponseStatusException.class);
            assertThat(((ResponseStatusException) addErr).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(((ResponseStatusException) addErr).getReason()).isEqualTo("Vendor listing not found");

            // Part C: productId + marketId resolution path in CartService.addItem vs deleteProduct
            authenticate(admin, "ADMIN");
            Long listing3Id = vendorListingService.createListing(
                    buildListingReq(product.getId(), supplierOne.getId(), marketOne.getId(), new BigDecimal("160.00"), 10)).getId();
            authenticate(customerOne, "CUSTOMER");
            cartService.addItem(addListingReq(listing3Id, 1));
            SecurityContextHolder.clearContext();

            CountDownLatch holdsCart1ForProd = new CountDownLatch(1);
            CountDownLatch deleteProdStarted = new CountDownLatch(1);
            CountDownLatch releaseCart1ForProd = new CountDownLatch(1);
            AtomicReference<Thread> deleteProdThreadRef = new AtomicReference<>();

            Future<Void> cart1HolderForProd = pool.submit(() -> writeTxTemplate.execute(status -> {
                cartRepository.findByUserIdForUpdate(customerOne.getId()).orElseThrow();
                holdsCart1ForProd.countDown();
                try {
                    assertThat(releaseCart1ForProd.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
                return null;
            }));
            assertThat(holdsCart1ForProd.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Void> deleteProdFuture = pool.submit(() -> {
                deleteProdThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    deleteProdStarted.countDown();
                    productService.deleteProduct(product.getId());
                    return null;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });
            assertThat(deleteProdStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(deleteProdThreadRef.get(), 1000);

            authenticate(customerTwo, "CUSTOMER");
            CartItemRequestDTO byProductReq = new CartItemRequestDTO();
            byProductReq.setProductId(product.getId());
            byProductReq.setMarketId(marketOne.getId());
            byProductReq.setQuantity(2);
            cartService.addItem(byProductReq);
            SecurityContextHolder.clearContext();

            releaseCart1ForProd.countDown();
            cart1HolderForProd.get(15, TimeUnit.SECONDS);
            deleteProdFuture.get(15, TimeUnit.SECONDS);
            assertThat(productRepository.findById(product.getId())).isEmpty();
            assertThat(cartItemRepository.existsByProductId(product.getId())).isFalse();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void cartMutationsSerializeCleanlyAgainstDeletionWithoutDeadlocks() throws Exception {
        authenticate(admin, "ADMIN");
        ProductResponseDTO product = productService.createProduct(
                buildProductReq("I3 CartMut Kiwi", new BigDecimal("85.00"), 10, marketOne.getId(), false));
        Long listingId = product.getVendors().get(0).getId();

        authenticate(customerOne, "CUSTOMER");
        CartResponseDTO seeded = cartService.addItem(addListingReq(listingId, 2));
        Long itemId = seeded.getItems().get(0).getId();
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // Update quantity holds Cart -> CartItems -> VendorListing lock first; deleteListing waits and succeeds cleanly
            CountDownLatch updateHoldsCart = new CountDownLatch(1);
            CountDownLatch deleteStarted = new CountDownLatch(1);
            CountDownLatch releaseUpdate = new CountDownLatch(1);
            AtomicReference<Thread> deleteThreadRef = new AtomicReference<>();

            Future<CartResponseDTO> updateFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(customerOne, "CUSTOMER");
                try {
                    CartItemUpdateRequestDTO req = new CartItemUpdateRequestDTO();
                    req.setQuantity(4);
                    CartResponseDTO res = cartService.updateItemQuantity(itemId, req);
                    updateHoldsCart.countDown();
                    assertThat(releaseUpdate.await(10, TimeUnit.SECONDS)).isTrue();
                    return res;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(updateHoldsCart.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Void> deleteFuture = pool.submit(() -> {
                deleteThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    deleteStarted.countDown();
                    vendorListingService.deleteListing(listingId);
                    return null;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(deleteStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(deleteThreadRef.get(), 1000);
            assertThat(deleteFuture.isDone()).isFalse();
            releaseUpdate.countDown();

            assertThat(updateFuture.get(15, TimeUnit.SECONDS).getTotalItems()).isEqualTo(4);
            deleteFuture.get(15, TimeUnit.SECONDS);

            assertThat(vendorListingRepository.findById(listingId)).isEmpty();
            assertThat(cartItemRepository.existsByVendorListingId(listingId)).isFalse();

            // Subsequent cart update/remove sees clean 404/no-op
            authenticate(customerOne, "CUSTOMER");
            CartItemUpdateRequestDTO afterDeleteReq = new CartItemUpdateRequestDTO();
            afterDeleteReq.setQuantity(3);
            assertThatThrownBy(() -> cartService.updateItemQuantity(itemId, afterDeleteReq))
                    .isInstanceOf(ResponseStatusException.class)
                    .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
            assertThat(cartService.clearCart().getItems()).isEmpty();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void adjustStockUpdateListingAndUpdateProductSerializeCleanlyAgainstDeletion() throws Exception {
        authenticate(admin, "ADMIN");
        ProductResponseDTO product1 = productService.createProduct(
                buildProductReq("I3 StockRace Pear", new BigDecimal("110.00"), 10, marketOne.getId(), false));
        Long listing1Id = product1.getVendors().get(0).getId();

        ProductResponseDTO product2 = productService.createProduct(
                buildProductReq("I3 UpdateRace Plum", new BigDecimal("130.00"), 10, marketTwo.getId(), false));
        Long product2Id = product2.getId();
        Long lowerListingId = product2.getVendors().get(0).getId();
        Long higherListingId = vendorListingService.createListing(
                buildListingReq(product2Id, supplierOne.getId(), marketOne.getId(), new BigDecimal("135.00"), 20)).getId();
        assertThat(lowerListingId).isLessThan(higherListingId);
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // AdjustStock holds VendorListing lock (+5, increments @Version) -> deleteListing waits and succeeds without ObjectOptimisticLockingFailureException
            CountDownLatch adjustHoldsLock = new CountDownLatch(1);
            CountDownLatch deleteStarted = new CountDownLatch(1);
            CountDownLatch releaseAdjust = new CountDownLatch(1);
            AtomicReference<Thread> deleteThreadRef = new AtomicReference<>();

            Future<InventoryMovementResponseDTO> adjustFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(admin, "ADMIN");
                try {
                    InventoryAdjustmentRequestDTO adj = new InventoryAdjustmentRequestDTO();
                    adj.setQuantityChanged(5);
                    adj.setMovementType("RESTOCK");
                    adj.setReason("Pre-delete restock");
                    InventoryMovementResponseDTO res = inventoryService.adjustStock(listing1Id, adj);
                    adjustHoldsLock.countDown();
                    assertThat(releaseAdjust.await(10, TimeUnit.SECONDS)).isTrue();
                    return res;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(adjustHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Void> deleteFuture = pool.submit(() -> {
                deleteThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    deleteStarted.countDown();
                    vendorListingService.deleteListing(listing1Id);
                    return null;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(deleteStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(deleteThreadRef.get(), 1000);
            assertThat(deleteFuture.isDone()).isFalse();
            releaseAdjust.countDown();

            assertThat(adjustFuture.get(15, TimeUnit.SECONDS).getNewStock()).isEqualTo(15);
            deleteFuture.get(15, TimeUnit.SECONDS);
            assertThat(vendorListingRepository.findById(listing1Id)).isEmpty();

            // VendorListingService.updateListing holds listing lock (increments @Version) -> deleteListing waits and succeeds cleanly
            authenticate(admin, "ADMIN");
            Long listing1bId = vendorListingService.createListing(
                    buildListingReq(product1.getId(), supplierOne.getId(), marketOne.getId(), new BigDecimal("112.00"), 10)).getId();
            SecurityContextHolder.clearContext();

            CountDownLatch updateListingHoldsLock = new CountDownLatch(1);
            CountDownLatch delete1bStarted = new CountDownLatch(1);
            CountDownLatch releaseUpdateListing = new CountDownLatch(1);
            AtomicReference<Thread> delete1bThreadRef = new AtomicReference<>();

            Future<VendorListingResponseDTO> updateListingFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(admin, "ADMIN");
                try {
                    VendorListingResponseDTO updated = vendorListingService.updateListing(
                            listing1bId,
                            buildListingReq(product1.getId(), supplierOne.getId(), marketOne.getId(), new BigDecimal("118.00"), 18));
                    updateListingHoldsLock.countDown();
                    assertThat(releaseUpdateListing.await(10, TimeUnit.SECONDS)).isTrue();
                    return updated;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(updateListingHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Void> delete1bFuture = pool.submit(() -> {
                delete1bThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    delete1bStarted.countDown();
                    vendorListingService.deleteListing(listing1bId);
                    return null;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(delete1bStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(delete1bThreadRef.get(), 1000);
            assertThat(delete1bFuture.isDone()).isFalse();
            releaseUpdateListing.countDown();

            assertThat(updateListingFuture.get(15, TimeUnit.SECONDS).getStockQuantity()).isEqualTo(18);
            delete1bFuture.get(15, TimeUnit.SECONDS);
            assertThat(vendorListingRepository.findById(listing1bId)).isEmpty();

            // Multi-market ProductService.updateProduct (dirty Product + applyToAllMarkets=true) holds locks -> deleteProduct waits and succeeds cleanly
            CountDownLatch updateProdHoldsLock = new CountDownLatch(1);
            CountDownLatch deleteProdStarted = new CountDownLatch(1);
            CountDownLatch releaseUpdateProd = new CountDownLatch(1);
            AtomicReference<Thread> deleteProdThreadRef = new AtomicReference<>();

            Future<ProductResponseDTO> updateProdFuture = pool.submit(() -> writeTxTemplate.execute(status -> {
                authenticate(admin, "ADMIN");
                try {
                    ProductResponseDTO updated = productService.updateProduct(
                            product2Id,
                            buildProductReq("I3 UpdateRace Plum Renamed", new BigDecimal("140.00"), 25, null, true));
                    updateProdHoldsLock.countDown();
                    assertThat(releaseUpdateProd.await(10, TimeUnit.SECONDS)).isTrue();
                    return updated;
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));

            assertThat(updateProdHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Void> deleteProdFuture = pool.submit(() -> {
                deleteProdThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    deleteProdStarted.countDown();
                    productService.deleteProduct(product2Id);
                    return null;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(deleteProdStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(deleteProdThreadRef.get(), 1000);
            assertThat(deleteProdFuture.isDone()).isFalse();
            releaseUpdateProd.countDown();

            assertThat(updateProdFuture.get(15, TimeUnit.SECONDS).getName()).isEqualTo("I3 UpdateRace Plum Renamed");
            deleteProdFuture.get(15, TimeUnit.SECONDS);
            assertThat(productRepository.findById(product2Id)).isEmpty();
            assertThat(vendorListingRepository.findByProductId(product2Id)).isEmpty();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void createListingAndAddToWishlistRaceCleanlyWithDeleteProductAndPreserveOtherErrors() throws Exception {
        authenticate(admin, "ADMIN");
        ProductResponseDTO productA = productService.createProduct(
                buildProductReq("I3 CreateWishlist Race", new BigDecimal("100.00"), 10, marketOne.getId(), false));
        Long productAId = productA.getId();
        Long listingAId = productA.getVendors().get(0).getId();

        // Seed customerOne cart so deleteProduct can pause on Cart lock before locking Product
        authenticate(customerOne, "CUSTOMER");
        cartService.addItem(addListingReq(listingAId, 1));
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            // Part A: Pre-lock concurrent createListing commits a new listing -> deleteProduct retries and cleans both!
            CountDownLatch holdsCart = new CountDownLatch(1);
            CountDownLatch deleteStarted = new CountDownLatch(1);
            CountDownLatch releaseCart = new CountDownLatch(1);
            AtomicReference<Thread> deleteThreadRef = new AtomicReference<>();

            Future<Void> cartHolder = pool.submit(() -> writeTxTemplate.execute(status -> {
                cartRepository.findByUserIdForUpdate(customerOne.getId()).orElseThrow();
                holdsCart.countDown();
                try {
                    assertThat(releaseCart.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
                return null;
            }));

            assertThat(holdsCart.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Void> deleteFuture = pool.submit(() -> {
                deleteThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    deleteStarted.countDown();
                    productService.deleteProduct(productAId);
                    return null;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(deleteStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(deleteThreadRef.get(), 1000);

            authenticate(admin, "ADMIN");
            VendorListingResponseDTO newListing = vendorListingService.createListing(
                    buildListingReq(productAId, supplierTwo.getId(), marketOne.getId(), new BigDecimal("105.00"), 5));
            SecurityContextHolder.clearContext();
            assertThat(vendorListingRepository.findById(newListing.getId())).isPresent();

            releaseCart.countDown();
            cartHolder.get(15, TimeUnit.SECONDS);
            deleteFuture.get(15, TimeUnit.SECONDS);

            assertThat(productRepository.findById(productAId)).isEmpty();
            assertThat(vendorListingRepository.findByProductId(productAId)).isEmpty();

            // Part B: deleteProduct racing simultaneously with createListing & addToWishlist produces either clean 404 or clean post-retry deletion (zero FK leaks)
            authenticate(admin, "ADMIN");
            ProductResponseDTO productB = productService.createProduct(
                    buildProductReq("I3 LockHold Delete", new BigDecimal("80.00"), 10, marketOne.getId(), false));
            Long productBId = productB.getId();
            SecurityContextHolder.clearContext();

            CountDownLatch writersReady = new CountDownLatch(3);
            CountDownLatch writersStart = new CountDownLatch(1);

            Future<Throwable> deleteBFuture = pool.submit(() -> {
                authenticate(admin, "ADMIN");
                try {
                    writersReady.countDown();
                    assertThat(writersStart.await(5, TimeUnit.SECONDS)).isTrue();
                    productService.deleteProduct(productBId);
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            Future<Throwable> createErrFuture = pool.submit(() -> {
                authenticate(admin, "ADMIN");
                try {
                    writersReady.countDown();
                    assertThat(writersStart.await(5, TimeUnit.SECONDS)).isTrue();
                    vendorListingService.createListing(
                            buildListingReq(productBId, supplierTwo.getId(), marketOne.getId(), new BigDecimal("85.00"), 3));
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            Future<Throwable> wishlistErrFuture = pool.submit(() -> {
                authenticate(customerOne, "CUSTOMER");
                try {
                    writersReady.countDown();
                    assertThat(writersStart.await(5, TimeUnit.SECONDS)).isTrue();
                    wishlistService.addToWishlist(wishlistReq(productBId));
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(writersReady.await(5, TimeUnit.SECONDS)).isTrue();
            writersStart.countDown();

            Throwable deleteBErr = deleteBFuture.get(15, TimeUnit.SECONDS);
            Throwable createErr = createErrFuture.get(15, TimeUnit.SECONDS);
            Throwable wishlistErr = wishlistErrFuture.get(15, TimeUnit.SECONDS);

            assertThat(deleteBErr).isNull();
            assertThat(productRepository.findById(productBId)).isEmpty();
            assertThat(vendorListingRepository.findByProductId(productBId)).isEmpty();
            assertThat(wishlistRepository.count()).isZero();
            if (createErr != null) {
                assertThat(createErr).isInstanceOf(ResponseStatusException.class);
                assertThat(((ResponseStatusException) createErr).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                assertThat(((ResponseStatusException) createErr).getReason()).isEqualTo("Product not found");
            }
            if (wishlistErr != null) {
                assertThat(wishlistErr).isInstanceOf(ResponseStatusException.class);
                assertThat(((ResponseStatusException) wishlistErr).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                assertThat(((ResponseStatusException) wishlistErr).getReason()).isEqualTo("Product not found");
            }

            // Non-product constraint failures are NOT misclassified as 404 Product not found
            authenticate(admin, "ADMIN");
            ProductResponseDTO validProd = productService.createProduct(
                    buildProductReq("I3 Valid Prod", new BigDecimal("60.00"), 10, marketOne.getId(), false));
            assertThatThrownBy(() -> vendorListingService.createListing(
                    buildListingReq(validProd.getId(), supplierOne.getId(), marketOne.getId(), new BigDecimal("65.00"), 5)))
                    .isInstanceOf(ResponseStatusException.class)
                    .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void outerTransactionDisablesRetryAndFailsCleanlyWith409OnConcurrentRace() throws Exception {
        authenticate(admin, "ADMIN");
        ProductResponseDTO product = productService.createProduct(
                buildProductReq("I3 OuterTx Guard", new BigDecimal("100.00"), 10, marketOne.getId(), false));
        Long listingId = product.getVendors().get(0).getId();

        authenticate(customerOne, "CUSTOMER");
        cartService.addItem(addListingReq(listingId, 1));
        SecurityContextHolder.clearContext();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch holdsCartOne = new CountDownLatch(1);
            CountDownLatch outerDeleteStarted = new CountDownLatch(1);
            CountDownLatch releaseCartOne = new CountDownLatch(1);
            AtomicReference<Thread> deleteThreadRef = new AtomicReference<>();

            Future<Void> cartHolder = pool.submit(() -> writeTxTemplate.execute(status -> {
                cartRepository.findByUserIdForUpdate(customerOne.getId()).orElseThrow();
                holdsCartOne.countDown();
                try {
                    assertThat(releaseCartOne.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
                return null;
            }));

            assertThat(holdsCartOne.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> outerDeleteErrFuture = pool.submit(() -> {
                deleteThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    writeTxTemplate.executeWithoutResult(status -> {
                        outerDeleteStarted.countDown();
                        vendorListingService.deleteListing(listingId);
                    });
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(outerDeleteStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitThreadBlockedOrWait(deleteThreadRef.get(), 1000);

            authenticate(customerTwo, "CUSTOMER");
            cartService.addItem(addListingReq(listingId, 1));
            SecurityContextHolder.clearContext();

            releaseCartOne.countDown();
            cartHolder.get(15, TimeUnit.SECONDS);

            Throwable err = outerDeleteErrFuture.get(15, TimeUnit.SECONDS);
            assertThat(err).isInstanceOf(ResponseStatusException.class);
            assertThat(((ResponseStatusException) err).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(vendorListingRepository.findById(listingId)).isPresent();
            assertThat(cartItemRepository.existsByVendorListingId(listingId)).isTrue();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void boundedRetryExhaustionReturnsClean409WithoutInfiniteLoopOrFkLeak() throws Exception {
        authenticate(admin, "ADMIN");
        ProductResponseDTO product = productService.createProduct(
                buildProductReq("I3 RetryCap Grape", new BigDecimal("95.00"), 50, marketOne.getId(), false));
        Long listingId = product.getVendors().get(0).getId();

        User c0 = customerOne;
        User c1 = customerTwo;
        User c2 = createUser("I3 C2", "i3.c2@fresh.in", "9876543012", marketOne, "CUSTOMER");
        User c3 = createUser("I3 C3", "i3.c3@fresh.in", "9876543013", marketOne, "CUSTOMER");
        User c4 = createUser("I3 C4", "i3.c4@fresh.in", "9876543014", marketOne, "CUSTOMER");
        User c5 = createUser("I3 C5", "i3.c5@fresh.in", "9876543015", marketOne, "CUSTOMER");
        List<User> blockers = List.of(c0, c1, c2, c3, c4);
        List<User> challengers = List.of(c1, c2, c3, c4, c5);

        authenticate(c0, "CUSTOMER");
        cartService.addItem(addListingReq(listingId, 1));
        for (User u : challengers) {
            authenticate(u, "CUSTOMER");
            cartService.getMyCart();
        }
        SecurityContextHolder.clearContext();

        // Chain 5 deterministic cart-lock barriers across all 5 retry attempts:
        // While deleteListing blocks on blocker[i]'s Cart lock, challenger[i] adds listingId and acquires the next blocker lock before blocker[i] releases.
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            CountDownLatch[] holderReady = new CountDownLatch[5];
            CountDownLatch[] holderRelease = new CountDownLatch[5];
            Future<?>[] holderFutures = new Future<?>[5];
            for (int i = 0; i < 5; i++) {
                holderReady[i] = new CountDownLatch(1);
                holderRelease[i] = new CountDownLatch(1);
            }

            holderFutures[0] = pool.submit(() -> lockCartAndAwait(blockers.get(0), holderReady[0], holderRelease[0]));
            assertThat(holderReady[0].await(5, TimeUnit.SECONDS)).isTrue();

            AtomicReference<Thread> deleteThreadRef = new AtomicReference<>();
            CountDownLatch deleteStarted = new CountDownLatch(1);
            Future<Throwable> deleteOutcome = pool.submit(() -> {
                deleteThreadRef.set(Thread.currentThread());
                authenticate(admin, "ADMIN");
                try {
                    deleteStarted.countDown();
                    vendorListingService.deleteListing(listingId);
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(deleteStarted.await(5, TimeUnit.SECONDS)).isTrue();

            for (int i = 0; i < 5; i++) {
                awaitThreadBlockedOrWait(deleteThreadRef.get(), 2000);
                Thread.sleep(100);
                assertThat(deleteOutcome.isDone()).isFalse();

                // Challenger i adds listingId and commits before blocker[i] releases
                authenticate(challengers.get(i), "CUSTOMER");
                cartService.addItem(addListingReq(listingId, 1));
                SecurityContextHolder.clearContext();

                if (i + 1 < 5) {
                    int next = i + 1;
                    holderFutures[next] = pool.submit(
                            () -> lockCartAndAwait(blockers.get(next), holderReady[next], holderRelease[next]));
                    assertThat(holderReady[next].await(5, TimeUnit.SECONDS)).isTrue();
                }

                holderRelease[i].countDown();
                holderFutures[i].get(15, TimeUnit.SECONDS);
            }

            Throwable err = deleteOutcome.get(15, TimeUnit.SECONDS);
            assertThat(err).isInstanceOf(ResponseStatusException.class);
            assertThat(((ResponseStatusException) err).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(vendorListingRepository.findById(listingId)).isPresent();
        } finally {
            pool.shutdownNow();
        }
    }

    private Void lockCartAndAwait(User user, CountDownLatch ready, CountDownLatch release) {
        return writeTxTemplate.execute(status -> {
            cartRepository.findByUserIdForUpdate(user.getId()).orElseThrow();
            ready.countDown();
            try {
                assertThat(release.await(15, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException ex) {
                throw new RuntimeException(ex);
            }
            return null;
        });
    }

    private CartItemRequestDTO addListingReq(Long listingId, int quantity) {
        CartItemRequestDTO req = new CartItemRequestDTO();
        req.setVendorListingId(listingId);
        req.setQuantity(quantity);
        return req;
    }

    private WishlistRequestDTO wishlistReq(Long productId) {
        WishlistRequestDTO req = new WishlistRequestDTO();
        req.setProductId(productId);
        return req;
    }

    private OrderRequestDTO codOrderReq(Long addressId) {
        OrderRequestDTO req = new OrderRequestDTO();
        req.setAddressId(addressId);
        req.setPaymentMethod("COD");
        return req;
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
        req.setSupplierId(supplierOne.getId());
        req.setMarketId(marketId);
        req.setApplyToAllMarkets(applyToAllMarkets);
        req.setActive(true);
        return req;
    }

    private VendorListingRequestDTO buildListingReq(
            Long productId,
            Long supplierId,
            Long marketId,
            BigDecimal price,
            int stockQuantity) {
        VendorListingRequestDTO req = new VendorListingRequestDTO();
        req.setProductId(productId);
        req.setSupplierId(supplierId);
        req.setMarketId(marketId);
        req.setPrice(price);
        req.setUnit("1 kg");
        req.setStockQuantity(stockQuantity);
        req.setAvailable(true);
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

    private Supplier createSupplier(String name) {
        Supplier s = new Supplier();
        s.setName(name);
        s.setActive(true);
        return supplierRepository.save(s);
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
