package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.config.DataInitializer;
import com.freshin.backend.dto.requestDTO.OrderRequestDTO;
import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.entity.Address;
import com.freshin.backend.entity.Cart;
import com.freshin.backend.entity.CartItem;
import com.freshin.backend.entity.Category;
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
class ConcurrentCheckoutAndDataInitializerTest {

    @Autowired
    private OrderService orderService;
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
    private OrderItemRepository orderItemRepository;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private InventoryMovementRepository inventoryMovementRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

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
    void concurrentCheckoutsDoNotOversellLimitedStock() throws Exception {
        Market market = new Market();
        market.setCode("CONC");
        market.setName("Hyderabad");
        market.setLabel("Hyderabad, Telangana");
        market.setHubName("Bowenpally Hub");
        market.setCity("Hyderabad");
        market.setState("Telangana");
        market.setPincode("500009");
        market.setActive(true);
        market = marketRepository.save(market);

        Category cat = new Category();
        cat.setName("Concurrent Fruits");
        cat.setEnabled(true);
        cat = categoryRepository.save(cat);

        Product product = new Product();
        product.setName("Limited Dragon Fruit");
        product.setCategory(cat);
        product.setActive(true);
        product = productRepository.save(product);

        Supplier supplier = new Supplier();
        supplier.setName("Conc Orchards");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        VendorListing listing = new VendorListing();
        listing.setProduct(product);
        listing.setSupplier(supplier);
        listing.setMarket(market);
        listing.setPrice(new BigDecimal("190.00"));
        listing.setUnit("1 pc");
        listing.setStockQuantity(3);
        listing.setAvailable(true);
        listing = vendorListingRepository.save(listing);

        User user1 = createUserWithCart("User One", "conc1@fresh.in", "9876590001", market, listing, 2);
        User user2 = createUserWithCart("User Two", "conc2@fresh.in", "9876590002", market, listing, 2);
        Long addr1 = addressRepository.findByUserIdOrderByIsDefaultDescUpdatedAtDesc(user1.getId()).get(0).getId();
        Long addr2 = addressRepository.findByUserIdOrderByIsDefaultDescUpdatedAtDesc(user2.getId()).get(0).getId();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch readyLatch = new CountDownLatch(2);
        CountDownLatch startLatch = new CountDownLatch(1);

        Callable<Boolean> task1 = () -> executeCheckout(user1, addr1, readyLatch, startLatch);
        Callable<Boolean> task2 = () -> executeCheckout(user2, addr2, readyLatch, startLatch);

        Future<Boolean> f1 = pool.submit(task1);
        Future<Boolean> f2 = pool.submit(task2);
        assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();

        List<Boolean> outcomes = List.of(f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS));
        pool.shutdown();

        long successes = outcomes.stream().filter(Boolean::booleanValue).count();
        long failures = outcomes.stream().filter(ok -> !ok).count();

        assertThat(successes).isEqualTo(1L);
        assertThat(failures).isEqualTo(1L);

        VendorListing finalListing = vendorListingRepository.findById(listing.getId()).orElseThrow();
        assertThat(finalListing.getStockQuantity()).isEqualTo(1);
    }

    @Test
    void sameCustomerConcurrentCheckoutsCreateOnlyOneOrderAndClearCart() throws Exception {
        Market market = new Market();
        market.setCode("CONC2");
        market.setName("Bengaluru");
        market.setLabel("Bengaluru, Karnataka");
        market.setHubName("Yeshwanthpur Hub");
        market.setCity("Bengaluru");
        market.setState("Karnataka");
        market.setPincode("560022");
        market.setActive(true);
        market = marketRepository.save(market);

        Category cat = new Category();
        cat.setName("Concurrent Same User Fruits");
        cat.setEnabled(true);
        cat = categoryRepository.save(cat);

        Product product = new Product();
        product.setName("Alphonso Mango");
        product.setCategory(cat);
        product.setActive(true);
        product = productRepository.save(product);

        Supplier supplier = new Supplier();
        supplier.setName("Single Cart Orchards");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        VendorListing listing = new VendorListing();
        listing.setProduct(product);
        listing.setSupplier(supplier);
        listing.setMarket(market);
        listing.setPrice(new BigDecimal("150.00"));
        listing.setUnit("1 kg");
        listing.setStockQuantity(10); // Sufficient for two 2-unit orders if cart lock were absent
        listing.setAvailable(true);
        listing = vendorListingRepository.save(listing);

        User customer = createUserWithCart("Same User", "sameuser@fresh.in", "9876590011", market, listing, 2);
        Long addressId = addressRepository.findByUserIdOrderByIsDefaultDescUpdatedAtDesc(customer.getId())
                .get(0)
                .getId();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch readyLatch = new CountDownLatch(2);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<CheckoutOutcome> outcomes;
        try {
            Callable<CheckoutOutcome> attempt = () -> executeCheckoutWithOutcome(customer, addressId, readyLatch, startLatch);
            Future<CheckoutOutcome> f1 = pool.submit(attempt);
            Future<CheckoutOutcome> f2 = pool.submit(attempt);
            assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
            startLatch.countDown();
            outcomes = List.of(f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        List<CheckoutOutcome> successes = outcomes.stream().filter(CheckoutOutcome::succeeded).toList();
        List<CheckoutOutcome> failures = outcomes.stream().filter(o -> !o.succeeded()).toList();
        assertThat(successes).hasSize(1);
        assertThat(failures).hasSize(1);
        assertThat(failures.get(0).httpStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(failures.get(0).reason()).contains("Your cart is empty");

        List<Order> customerOrders = orderRepository.findByUserIdOrderByCreatedAtDesc(customer.getId());
        assertThat(customerOrders).hasSize(1);
        Order onlyOrder = customerOrders.get(0);
        assertThat(onlyOrder.getId()).isEqualTo(successes.get(0).order().getId());

        List<OrderItem> orderItems = orderItemRepository.findByOrderId(onlyOrder.getId());
        assertThat(orderItems).hasSize(1);
        assertThat(orderItems.get(0).getQuantity()).isEqualTo(2);

        VendorListing updatedListing = vendorListingRepository.findById(listing.getId()).orElseThrow();
        assertThat(updatedListing.getStockQuantity()).isEqualTo(8);

        List<InventoryMovement> movements = inventoryMovementRepository.findByVendorListingIdWithDetails(listing.getId());
        assertThat(movements).hasSize(1);
        assertThat(movements.get(0).getMovementType()).isEqualTo("ORDER_DEDUCTION");
        assertThat(movements.get(0).getPreviousStock()).isEqualTo(10);
        assertThat(movements.get(0).getQuantityChanged()).isEqualTo(-2);
        assertThat(movements.get(0).getNewStock()).isEqualTo(8);

        List<Payment> payments = paymentRepository.findByOrderIdOrderByCreatedAtDesc(onlyOrder.getId());
        assertThat(payments).hasSize(1);
        assertThat(payments.get(0).getPaymentMethod()).isEqualTo("COD");
        assertThat(payments.get(0).getStatus()).isEqualTo("COD_PENDING");

        Cart remainingCart = cartRepository.findByUserIdWithItems(customer.getId()).orElseThrow();
        assertThat(remainingCart.getItems()).isEmpty();
    }

    @Test
    void dataInitializerBootstrapsAdminOnlyWhenEnvConfiguredAndRemainsIdempotent() {
        Role adminRole = roleRepository.findByNameIgnoreCase("ADMIN").orElseGet(() -> {
            Role r = new Role();
            r.setName("ADMIN");
            return roleRepository.save(r);
        });
        assertThat(adminRole.getName()).isEqualTo("ADMIN");

        DataInitializer blankInitializer = new DataInitializer(
                userRepository, roleRepository, userRoleRepository, passwordEncoder, "", "", "Admin");
        blankInitializer.run(new DefaultApplicationArguments());
        assertThat(userRepository.countByRoleName("ADMIN")).isZero();

        DataInitializer configuredInitializer = new DataInitializer(
                userRepository, roleRepository, userRoleRepository, passwordEncoder,
                "boot.admin@fresh.in", "StrongBootPass9", "Bootstrap Admin");
        configuredInitializer.run(new DefaultApplicationArguments());
        configuredInitializer.run(new DefaultApplicationArguments());

        assertThat(userRepository.findByEmailIgnoreCase("boot.admin@fresh.in")).isPresent();
        assertThat(userRepository.countByRoleName("ADMIN")).isEqualTo(1L);
    }

    private CheckoutOutcome executeCheckoutWithOutcome(
            User user,
            Long addressId,
            CountDownLatch readyLatch,
            CountDownLatch startLatch) throws Exception {
        try {
            CustomUserDetails details = new CustomUserDetails(
                    user.getId(),
                    user.getFullName(),
                    user.getEmail(),
                    user.getMobile(),
                    user.getPassword(),
                    "ACTIVE",
                    List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))
            );
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));

            OrderRequestDTO req = new OrderRequestDTO();
            req.setAddressId(addressId);
            req.setPaymentMethod("COD");

            readyLatch.countDown();
            startLatch.await(5, TimeUnit.SECONDS);
            OrderResponseDTO created = orderService.placeOrder(req);
            return new CheckoutOutcome(true, created, HttpStatus.CREATED.value(), null);
        } catch (ResponseStatusException ex) {
            return new CheckoutOutcome(false, null, ex.getStatusCode().value(), ex.getReason());
        } catch (RuntimeException ex) {
            return new CheckoutOutcome(false, null, null, ex.getMessage());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private Boolean executeCheckout(
            User user,
            Long addressId,
            CountDownLatch readyLatch,
            CountDownLatch startLatch) throws Exception {
        return executeCheckoutWithOutcome(user, addressId, readyLatch, startLatch).succeeded();
    }

    private record CheckoutOutcome(
            boolean succeeded,
            OrderResponseDTO order,
            Integer httpStatus,
            String reason) {
    }

    private User createUserWithCart(
            String name,
            String email,
            String mobile,
            Market market,
            VendorListing listing,
            int quantity) {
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

        Address addr = new Address();
        addr.setUser(u);
        addr.setFullName(name);
        addr.setMobileNumber(mobile);
        addr.setHouseNo("10");
        addr.setStreetArea("Madhapur");
        addr.setCity("Hyderabad");
        addr.setState("Telangana");
        addr.setPinCode("500081");
        addr.setLabel("Home");
        addr.setIsDefault(true);
        addressRepository.save(addr);

        Cart cart = new Cart();
        cart.setUser(u);
        cart.setItems(new ArrayList<>());
        cart = cartRepository.save(cart);

        CartItem item = new CartItem();
        item.setCart(cart);
        item.setVendorListing(listing);
        item.setQuantity(quantity);
        cartItemRepository.save(item);

        return u;
    }
}
