package com.freshin.backend.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Coupon;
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

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RepositoryQueriesTest {

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRoleRepository userRoleRepository;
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
    private OrderRepository orderRepository;
    @Autowired
    private OrderItemRepository orderItemRepository;
    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void customJpqlAggregationLockingAndLookupQueriesWorkAgainstDatabase() {
        Market market = new Market();
        market.setCode("REPO");
        market.setName("Mumbai");
        market.setLabel("Mumbai, Maharashtra");
        market.setHubName("Vashi APMC");
        market.setCity("Mumbai");
        market.setState("Maharashtra");
        market.setPincode("400703");
        market.setActive(true);
        market = marketRepository.save(market);

        Role customerRole = roleRepository.findByNameIgnoreCase("CUSTOMER").orElseGet(() -> {
            Role r = new Role();
            r.setName("CUSTOMER");
            return roleRepository.save(r);
        });

        User user = new User();
        user.setFullName("Repo Tester");
        user.setEmail("repo@fresh.in");
        user.setMobile("9876512345");
        user.setPassword("$2a$10$hash");
        user.setPreferredMarket(market);
        user.setStatus("ACTIVE");
        user = userRepository.save(user);

        UserRole ur = new UserRole();
        ur.setId(new UserRoleId(user.getId(), customerRole.getId()));
        ur.setUser(user);
        ur.setRole(customerRole);
        userRoleRepository.save(ur);

        assertThat(userRepository.findByEmailOrMobile("9876512345")).isPresent();
        assertThat(userRoleRepository.existsByUserIdAndRoleNameIgnoreCase(user.getId(), "CUSTOMER")).isTrue();

        Category cat = new Category();
        cat.setName("Exotic Repo Fruits");
        cat.setEnabled(true);
        cat = categoryRepository.save(cat);

        Product product = new Product();
        product.setName("Avocado");
        product.setCategory(cat);
        product.setActive(true);
        product = productRepository.save(product);

        Supplier supplier = new Supplier();
        supplier.setName("West Farms");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        VendorListing listing = new VendorListing();
        listing.setProduct(product);
        listing.setSupplier(supplier);
        listing.setMarket(market);
        listing.setPrice(new BigDecimal("140.00"));
        listing.setUnit("1 pc");
        listing.setStockQuantity(4);
        listing.setLowStockThreshold(5);
        listing.setAvailable(true);
        listing = vendorListingRepository.save(listing);

        final Long listingId = listing.getId();
        assertThat(vendorListingRepository.findAllByIdInForUpdate(List.of(listingId))).hasSize(1);
        assertThat(vendorListingRepository.findLowOrOutOfStock())
                .anyMatch(vl -> vl.getId().equals(listingId));

        Coupon coupon = new Coupon();
        coupon.setCode("REPO10");
        coupon.setDiscountType("PERCENT");
        coupon.setDiscountValue(new BigDecimal("10.00"));
        coupon.setUsageLimit(20);
        coupon.setStartDate(LocalDateTime.now().minusDays(1));
        coupon.setExpiryDate(LocalDateTime.now().plusDays(10));
        coupon.setActive(true);
        coupon = couponRepository.saveAndFlush(coupon);
        entityManager.clear();

        Coupon lockedLower = couponRepository.findByCodeIgnoreCaseForUpdate("repo10").orElseThrow();
        assertThat(lockedLower.getId()).isEqualTo(coupon.getId());
        assertThat(entityManager.getLockMode(lockedLower)).isEqualTo(LockModeType.PESSIMISTIC_WRITE);

        entityManager.clear();
        Coupon lockedUpper = couponRepository.findByCodeIgnoreCaseForUpdate("REPO10").orElseThrow();
        Coupon lockedMixed = couponRepository.findByCodeIgnoreCaseForUpdate("RePo10").orElseThrow();
        assertThat(lockedUpper.getId()).isEqualTo(coupon.getId());
        assertThat(lockedMixed.getId()).isEqualTo(coupon.getId());
        assertThat(entityManager.getLockMode(lockedMixed)).isEqualTo(LockModeType.PESSIMISTIC_WRITE);

        Order order = new Order();
        order.setOrderNumber("ORD-REPO-001");
        order.setUser(user);
        order.setMarket(market);
        order.setDeliveryFullName(user.getFullName());
        order.setDeliveryMobileNumber(user.getMobile());
        order.setDeliveryHouseNo("1");
        order.setDeliveryStreetArea("Vashi");
        order.setDeliveryCity("Mumbai");
        order.setDeliveryState("Maharashtra");
        order.setDeliveryPinCode("400703");
        order.setSubtotal(new BigDecimal("280.00"));
        order.setDeliveryFee(BigDecimal.ZERO);
        order.setDiscountAmount(BigDecimal.ZERO);
        order.setTotalAmount(new BigDecimal("280.00"));
        order.setStatus("DELIVERED");
        order.setPaymentMethod("COD");
        order.setPaymentStatus("PAID");

        OrderItem item = new OrderItem();
        item.setOrder(order);
        item.setVendorListing(listing);
        item.setProductName(product.getName());
        item.setSupplierName(supplier.getName());
        item.setUnit(listing.getUnit());
        item.setQuantity(2);
        item.setUnitPrice(listing.getPrice());
        item.setSubtotal(new BigDecimal("280.00"));
        order.getItems().add(item);
        order = orderRepository.save(order);

        assertThat(orderRepository.sumNonCancelledRevenue()).isEqualByComparingTo("280.00");
        assertThat(orderItemRepository.sumSoldQuantityByProductId(product.getId())).isEqualTo(2L);
        assertThat(orderItemRepository.aggregateCategorySales()).isNotEmpty();
        assertThat(orderRepository.findByIdAndUserIdWithDetails(order.getId(), user.getId())).isPresent();
    }
}
