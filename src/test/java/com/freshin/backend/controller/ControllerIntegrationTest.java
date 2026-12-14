package com.freshin.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.OrderItem;
import com.freshin.backend.entity.Product;
import com.freshin.backend.entity.Role;
import com.freshin.backend.entity.Subcategory;
import com.freshin.backend.entity.Supplier;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.UserRole;
import com.freshin.backend.entity.UserRoleId;
import com.freshin.backend.entity.VendorListing;
import com.freshin.backend.repository.CategoryRepository;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.ProductRepository;
import com.freshin.backend.repository.RoleRepository;
import com.freshin.backend.repository.SubcategoryRepository;
import com.freshin.backend.repository.SupplierRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.UserRoleRepository;
import com.freshin.backend.repository.VendorListingRepository;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ControllerIntegrationTest {

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRoleRepository userRoleRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private MarketRepository marketRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private SubcategoryRepository subcategoryRepository;
    @Autowired
    private SupplierRepository supplierRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private VendorListingRepository vendorListingRepository;
    @Autowired
    private OrderRepository orderRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        Role customerRole = roleRepository.findByNameIgnoreCase("CUSTOMER")
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName("CUSTOMER");
                    return roleRepository.save(r);
                });
        Role adminRole = roleRepository.findByNameIgnoreCase("ADMIN")
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName("ADMIN");
                    return roleRepository.save(r);
                });

        if (userRepository.findByEmailIgnoreCase("admin.ctrl@fresh.in").isEmpty()) {
            User admin = new User();
            admin.setFullName("Portal Admin");
            admin.setEmail("admin.ctrl@fresh.in");
            admin.setMobile("9876540000");
            admin.setPassword(passwordEncoder.encode("AdminPass123"));
            admin.setStatus("ACTIVE");
            admin = userRepository.save(admin);

            UserRole ur = new UserRole();
            ur.setId(new UserRoleId(admin.getId(), adminRole.getId()));
            ur.setUser(admin);
            ur.setRole(adminRole);
            userRoleRepository.save(ur);
        }

        // Ensure CUSTOMER role exists before customer registration tests
        customerRole.getName();
    }

    @Test
    void fullAdminSetupAndCustomerCheckoutFlowWorksEndToEndOverHttp() throws Exception {
        // 1. Admin Login
        MvcResult adminLoginRes = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "emailOrMobile": "admin.ctrl@fresh.in",
                                  "password": "AdminPass123"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andReturn();
        String adminToken = readJson(adminLoginRes).get("token").asText();

        // 2. Admin creates Market, Category, Supplier, Product (with VendorListing), Coupon, Delivery Partner & Settings
        long marketId = readJson(mockMvc.perform(post("/api/admin/markets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "HYDCTRL",
                                  "name": "Hyderabad Central",
                                  "city": "Hyderabad",
                                  "state": "Telangana",
                                  "pincode": "500001",
                                  "active": true,
                                  "hub": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn()).get("id").asLong();

        long categoryId = readJson(mockMvc.perform(post("/api/admin/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Fresh Fruits",
                                  "groupName": "Produce",
                                  "subcategories": ["Berries", "Apples"],
                                  "enabled": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subcategories", hasSize(2)))
                .andReturn()).get("id").asLong();

        long supplierId = readJson(mockMvc.perform(post("/api/admin/suppliers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Mahabaleshwar Farms",
                                  "contactPerson": "Ramesh",
                                  "phone": "9876511111",
                                  "active": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn()).get("id").asLong();

        JsonNode productJson = readJson(mockMvc.perform(post("/api/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Organic Strawberries",
                                  "categoryId": %d,
                                  "organic": true,
                                  "featured": true,
                                  "price": 180.00,
                                  "originalPrice": 220.00,
                                  "unit": "250 g",
                                  "stockQuantity": 20,
                                  "lowStockThreshold": 5,
                                  "supplierId": %d,
                                  "marketId": %d
                                }
                                """.formatted(categoryId, supplierId, marketId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.vendors", hasSize(1)))
                .andReturn());
        long productId = productJson.get("id").asLong();
        long listingId = productJson.get("vendors").get(0).get("id").asLong();

        String startIso = LocalDateTime.now().minusDays(1).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        String expiryIso = LocalDateTime.now().plusDays(15).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        mockMvc.perform(post("/api/admin/coupons")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "BERRY20",
                                  "discountType": "PERCENT",
                                  "discountValue": 20.00,
                                  "minimumOrderValue": 100.00,
                                  "maximumDiscount": 60.00,
                                  "usageLimit": 50,
                                  "requiresOrganic": true,
                                  "startDate": "%s",
                                  "expiryDate": "%s"
                                }
                                """.formatted(startIso, expiryIso)))
                .andExpect(status().isCreated());

        mockMvc.perform(put("/api/admin/settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "storeName": "Fresh.in",
                                  "supportEmail": "support@fresh.in",
                                  "supportPhone": "1800120345",
                                  "freeDeliveryThreshold": 300.00,
                                  "standardDeliveryFee": 40.00,
                                  "sameDayCutoffHour": 14
                                }
                                """))
                .andExpect(status().isOk());

        // 3. Public catalog endpoints work without auth
        mockMvc.perform(get("/api/markets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(1))));

        mockMvc.perform(get("/api/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(1))));

        mockMvc.perform(get("/api/products").param("marketId", String.valueOf(marketId)).param("q", "strawberry"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].name").value("Organic Strawberries"));

        // 4. Customer registers & checks out end-to-end
        MvcResult regRes = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Neha Kapoor",
                                  "email": "neha.ctrl@fresh.in",
                                  "mobile": "9876543999",
                                  "password": "FreshUser12",
                                  "preferredMarketId": %d
                                }
                                """.formatted(marketId)))
                .andExpect(status().isCreated())
                .andReturn();
        String customerToken = readJson(regRes).get("token").asText();

        // Customer blocked from Admin endpoints
        mockMvc.perform(get("/api/admin/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        // Profile update
        mockMvc.perform(patch("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "preferredPaymentMethod": "COD",
                                  "themePreference": "DARK"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preferredPaymentMethod").value("COD"))
                .andExpect(jsonPath("$.themePreference").value("DARK"));

        // Wishlist & Address
        mockMvc.perform(post("/api/wishlist")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "productId": %d }
                                """.formatted(productId)))
                .andExpect(status().isCreated());

        long addressId = readJson(mockMvc.perform(post("/api/addresses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Neha Kapoor",
                                  "mobileNumber": "9876543999",
                                  "houseNo": "402",
                                  "streetArea": "Hitech City",
                                  "city": "Hyderabad",
                                  "state": "Telangana",
                                  "pinCode": "500081",
                                  "label": "Home"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn()).get("id").asLong();

        // Cart add & Coupon validate & Checkout preview
        mockMvc.perform(post("/api/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "vendorListingId": %d,
                                  "quantity": 1
                                }
                                """.formatted(listingId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subtotal").value(180.0));

        mockMvc.perform(post("/api/coupons/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "code": "BERRY20" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.discountAmount").value(36.0));

        mockMvc.perform(post("/api/orders/preview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .param("couponCode", "BERRY20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(184.0));

        // Place COD order
        long orderId = readJson(mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "addressId": %d,
                                  "couponCode": "BERRY20",
                                  "paymentMethod": "COD"
                                }
                                """.formatted(addressId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalAmount").value(184.0))
                .andReturn()).get("id").asLong();

        // Initiate COD payment & verify payment history visibility
        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "orderId": %d,
                                  "paymentMethod": "COD"
                                }
                                """.formatted(orderId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COD_PENDING"));

        // 5. Admin adjusts stock, assigns delivery partner, updates order -> DELIVERED, checks dashboard
        mockMvc.perform(patch("/api/admin/inventory/" + listingId + "/adjust")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "quantityChanged": 5,
                                  "movementType": "RESTOCK",
                                  "reason": "Fresh afternoon arrival"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newStock").value(24));

        long partnerId = readJson(mockMvc.perform(post("/api/admin/delivery/partners")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Ravi Rider",
                                  "phone": "9876508877",
                                  "vehicleType": "Scooter",
                                  "serviceZone": "Hitech City"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn()).get("id").asLong();

        mockMvc.perform(patch("/api/admin/delivery/orders/" + orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deliveryPartnerId": %d,
                                  "status": "DELIVERED"
                                }
                                """.formatted(partnerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"));

        mockMvc.perform(get("/api/admin/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalOrders", greaterThanOrEqualTo(1)));

        mockMvc.perform(delete("/api/wishlist/" + productId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.removed").value(true));
    }

    @Test
    void publicProductDetailEnforcesActiveGuardsWhileAdminRetainsVisibility() throws Exception {
        String adminToken = loginAsAdmin();

        Market activeMktOne = createMarket("P1M1", "Hyderabad", true);
        Market activeMktTwo = createMarket("P1M2", "Bengaluru", true);
        Market inactiveMkt = createMarket("P1M3", "Chennai", false);

        Category enabledCategory = createCategory("P1 Fruits", true);
        Category disabledCategory = createCategory("P1 Disabled Cat", false);
        Subcategory enabledSub = createSubcategory(enabledCategory, "P1 Berries", true);
        Subcategory disabledSub = createSubcategory(enabledCategory, "P1 Hidden Sub", false);

        Supplier supplierOne = createSupplier("P1 Farm One");
        Supplier supplierTwo = createSupplier("P1 Farm Two");

        Product visibleProduct = createProduct("P1 Visible Strawberries", enabledCategory, enabledSub, true);
        VendorListing availMktOne = createListing(visibleProduct, supplierOne, activeMktOne, new BigDecimal("120.00"), 10, true);
        createListing(visibleProduct, supplierTwo, activeMktOne, new BigDecimal("140.00"), 10, false);
        VendorListing availMktTwo = createListing(visibleProduct, supplierOne, activeMktTwo, new BigDecimal("130.00"), 8, true);
        VendorListing availInactiveMkt = createListing(visibleProduct, supplierOne, inactiveMkt, new BigDecimal("110.00"), 5, true);

        // Missing marketId -> returns only available listings across active markets (excludes unavailable & inactive market)
        mockMvc.perform(get("/api/products/" + visibleProduct.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(visibleProduct.getId()))
                .andExpect(jsonPath("$.vendors", hasSize(2)))
                .andExpect(jsonPath("$.vendors[0].id").value(availMktOne.getId()))
                .andExpect(jsonPath("$.vendors[1].id").value(availMktTwo.getId()))
                .andExpect(jsonPath("$.availabilityStatus").value("IN_STOCK"));

        // Explicit valid active marketId -> returns only available listings from that market
        mockMvc.perform(get("/api/products/" + visibleProduct.getId())
                        .param("marketId", String.valueOf(activeMktOne.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vendors", hasSize(1)))
                .andExpect(jsonPath("$.vendors[0].id").value(availMktOne.getId()))
                .andExpect(jsonPath("$.marketId").value(activeMktOne.getId()));

        // Explicit inactive marketId -> 400
        mockMvc.perform(get("/api/products/" + visibleProduct.getId())
                        .param("marketId", String.valueOf(inactiveMkt.getId())))
                .andExpect(status().isBadRequest());

        // Explicit unknown marketId -> 404
        mockMvc.perform(get("/api/products/" + visibleProduct.getId())
                        .param("marketId", "999999"))
                .andExpect(status().isNotFound());

        // Nonexistent product -> 404
        mockMvc.perform(get("/api/products/999999"))
                .andExpect(status().isNotFound());

        // Active product with no available listings -> 200 with empty vendors and OUT_OF_STOCK
        Product noAvailListingsProd = createProduct("P1 Out Of Stock", enabledCategory, enabledSub, true);
        createListing(noAvailListingsProd, supplierOne, activeMktOne, new BigDecimal("95.00"), 5, false);
        createListing(noAvailListingsProd, supplierOne, inactiveMkt, new BigDecimal("90.00"), 5, true);

        mockMvc.perform(get("/api/products/" + noAvailListingsProd.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vendors", hasSize(0)))
                .andExpect(jsonPath("$.stockQuantity").value(0))
                .andExpect(jsonPath("$.availabilityStatus").value("OUT_OF_STOCK"));

        mockMvc.perform(get("/api/products/" + noAvailListingsProd.getId())
                        .param("marketId", String.valueOf(activeMktOne.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vendors", hasSize(0)))
                .andExpect(jsonPath("$.availabilityStatus").value("OUT_OF_STOCK"));

        // Inactive product -> 404 publicly, 200 for admin
        Product inactiveProduct = createProduct("P1 Inactive Mango", enabledCategory, enabledSub, false);
        createListing(inactiveProduct, supplierOne, activeMktOne, new BigDecimal("150.00"), 12, true);

        mockMvc.perform(get("/api/products/" + inactiveProduct.getId()))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/admin/products/" + inactiveProduct.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(inactiveProduct.getId()))
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.vendors", hasSize(1)));

        // Admin product detail without marketId also retains all listings including unavailable & inactive markets
        mockMvc.perform(get("/api/admin/products/" + visibleProduct.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vendors", hasSize(4)));

        // Admin product detail with explicit inactive marketId retains available listing in that inactive market
        mockMvc.perform(get("/api/admin/products/" + visibleProduct.getId())
                        .param("marketId", String.valueOf(inactiveMkt.getId()))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vendors", hasSize(1)))
                .andExpect(jsonPath("$.vendors[0].id").value(availInactiveMkt.getId()))
                .andExpect(jsonPath("$.marketId").value(inactiveMkt.getId()));

        // Product with disabled category -> 404 publicly, 200 for admin
        Product disabledCatProduct = createProduct("P1 Disabled Cat Item", disabledCategory, null, true);
        mockMvc.perform(get("/api/products/" + disabledCatProduct.getId()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/admin/products/" + disabledCatProduct.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(disabledCatProduct.getId()));

        // Product with disabled subcategory -> 404 publicly, 200 for admin
        Product disabledSubProduct = createProduct("P1 Disabled Sub Item", enabledCategory, disabledSub, true);
        mockMvc.perform(get("/api/products/" + disabledSubProduct.getId()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/admin/products/" + disabledSubProduct.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(disabledSubProduct.getId()));
    }

    @Test
    void publicCategoryAndSubcategoryEndpointsEnforceEnabledGuardsWhileAdminRetainsVisibility() throws Exception {
        String adminToken = loginAsAdmin();

        Category enabledCategory = createCategory("P1 Enabled Cat", true);
        Subcategory activeSub = createSubcategory(enabledCategory, "P1 Active Sub", true);
        Subcategory disabledSub = createSubcategory(enabledCategory, "P1 Disabled Sub", false);

        Category disabledCategory = createCategory("P1 Disabled Cat Two", false);
        createSubcategory(disabledCategory, "P1 Child Under Disabled", true);

        // Public enabled category detail returns 200 with enabled subcategories only
        mockMvc.perform(get("/api/categories/" + enabledCategory.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(enabledCategory.getId()))
                .andExpect(jsonPath("$.subcategories", hasSize(1)))
                .andExpect(jsonPath("$.subcategories[0].id").value(activeSub.getId()));

        // Public subcategories of enabled category returns enabled subcategories only
        mockMvc.perform(get("/api/categories/" + enabledCategory.getId() + "/subcategories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(activeSub.getId()));

        // Public disabled category detail & subcategories -> 404
        mockMvc.perform(get("/api/categories/" + disabledCategory.getId()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/categories/" + disabledCategory.getId() + "/subcategories"))
                .andExpect(status().isNotFound());

        // Missing category -> 404
        mockMvc.perform(get("/api/categories/999999"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/categories/999999/subcategories"))
                .andExpect(status().isNotFound());

        // Admin category detail retains disabled subcategories & disabled categories
        mockMvc.perform(get("/api/admin/categories/" + enabledCategory.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subcategories", hasSize(2)));

        mockMvc.perform(get("/api/admin/categories/" + disabledCategory.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.subcategories", hasSize(1)));

        mockMvc.perform(get("/api/admin/categories/" + enabledCategory.getId() + "/subcategories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        mockMvc.perform(get("/api/admin/subcategories/" + disabledSub.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));
    }

    @Test
    void subcategoryReassignmentAndDeletionPreserveProductCategoryIntegrity() throws Exception {
        String adminToken = loginAsAdmin();

        Category catA = createCategory("P2 Fruits", true);
        Category catB = createCategory("P2 Berries", true);
        Subcategory linkedSub = createSubcategory(catA, "P2 Apples", true);
        Subcategory unlinkedSub = createSubcategory(catA, "P2 Pears", true);
        Product product = createProduct("P2 Gala Apple", catA, linkedSub, true);

        // Same-category update (name, description, imageUrl, enabled) succeeds even with referencing products
        mockMvc.perform(put("/api/admin/subcategories/" + linkedSub.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "P2 Apples Updated",
                                  "description": "Crisp orchard apples",
                                  "imageUrl": "https://cdn.fresh.in/apples.png",
                                  "enabled": false,
                                  "categoryId": %d
                                }
                                """.formatted(catA.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("P2 Apples Updated"))
                .andExpect(jsonPath("$.description").value("Crisp orchard apples"))
                .andExpect(jsonPath("$.imageUrl").value("https://cdn.fresh.in/apples.png"))
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.categoryId").value(catA.getId()));

        // Moving a referenced subcategory to another category returns 409 and never rewrites product category
        mockMvc.perform(put("/api/admin/subcategories/" + linkedSub.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "P2 Apples Updated",
                                  "enabled": true,
                                  "categoryId": %d
                                }
                                """.formatted(catB.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value("Cannot move subcategory to another category while products reference it"))
                .andExpect(jsonPath("$.path").value("/api/admin/subcategories/" + linkedSub.getId()));

        Product reloadedProduct = productRepository.findById(product.getId()).orElseThrow();
        assertThat(reloadedProduct.getCategory().getId()).isEqualTo(catA.getId());
        assertThat(reloadedProduct.getSubcategory().getId()).isEqualTo(linkedSub.getId());

        // Moving an unreferenced subcategory to another category succeeds
        mockMvc.perform(put("/api/admin/subcategories/" + unlinkedSub.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "P2 Pears Moved",
                                  "enabled": true,
                                  "categoryId": %d
                                }
                                """.formatted(catB.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryId").value(catB.getId()))
                .andExpect(jsonPath("$.categoryName").value("P2 Berries"));

        // Deleting a referenced subcategory returns 409; deleting an unreferenced subcategory returns 204
        mockMvc.perform(delete("/api/admin/subcategories/" + linkedSub.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value("Cannot delete subcategory with existing products"));

        mockMvc.perform(delete("/api/admin/subcategories/" + unlinkedSub.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());
        assertThat(subcategoryRepository.findById(unlinkedSub.getId())).isEmpty();
    }

    @Test
    void categorySyncDeletionAndProductPairingEnforceSubcategoryIntegrity() throws Exception {
        String adminToken = loginAsAdmin();

        Market market = createMarket("P2M1", "Hyderabad", true);
        Supplier supplier = createSupplier("P2 Farm");
        Category primaryCat = createCategory("P2 Greens", true);
        Category secondaryCat = createCategory("P2 Herbs", true);
        Subcategory keptSub = createSubcategory(primaryCat, "Spinach", true);
        Subcategory removableSub = createSubcategory(primaryCat, "Kale", true);
        Subcategory foreignSub = createSubcategory(secondaryCat, "Basil", true);

        // Create product with valid category/subcategory pair -> 201
        JsonNode createdProduct = readJson(mockMvc.perform(post("/api/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "P2 Baby Spinach",
                                  "categoryId": %d,
                                  "subcategoryId": %d,
                                  "price": 65.00,
                                  "originalPrice": 80.00,
                                  "unit": "250 g",
                                  "stockQuantity": 10,
                                  "lowStockThreshold": 2,
                                  "supplierId": %d,
                                  "marketId": %d
                                }
                                """.formatted(primaryCat.getId(), keptSub.getId(), supplier.getId(), market.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categoryId").value(primaryCat.getId()))
                .andExpect(jsonPath("$.subcategoryId").value(keptSub.getId()))
                .andReturn());
        long productId = createdProduct.get("id").asLong();

        // Create and update with mismatched category/subcategory pair -> 400
        mockMvc.perform(post("/api/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "P2 Invalid Pair",
                                  "categoryId": %d,
                                  "subcategoryId": %d
                                }
                                """.formatted(primaryCat.getId(), foreignSub.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(put("/api/admin/products/" + productId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "P2 Baby Spinach Updated",
                                  "categoryId": %d,
                                  "subcategoryId": %d,
                                  "price": 70.00,
                                  "marketId": %d
                                }
                                """.formatted(primaryCat.getId(), foreignSub.getId(), market.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // Valid product update preserves I2 listing behavior -> 200
        mockMvc.perform(put("/api/admin/products/" + productId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "P2 Baby Spinach Updated",
                                  "categoryId": %d,
                                  "subcategoryId": %d,
                                  "price": 72.00,
                                  "stockQuantity": 14,
                                  "supplierId": %d,
                                  "marketId": %d
                                }
                                """.formatted(primaryCat.getId(), keptSub.getId(), supplier.getId(), market.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("P2 Baby Spinach Updated"))
                .andExpect(jsonPath("$.vendors[0].price").value(72.0))
                .andExpect(jsonPath("$.vendors[0].stockQuantity").value(14));

        // Category update removing only unreferenced subcategory succeeds -> 200
        mockMvc.perform(put("/api/admin/categories/" + primaryCat.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "P2 Greens Updated",
                                  "groupName": "Produce",
                                  "subcategories": ["Spinach"],
                                  "enabled": true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("P2 Greens Updated"))
                .andExpect(jsonPath("$.subcategories", hasSize(1)));
        assertThat(subcategoryRepository.findById(removableSub.getId())).isEmpty();

        // Category update removing a referenced subcategory fails -> 409
        mockMvc.perform(put("/api/admin/categories/" + primaryCat.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "P2 Greens Should Not Rename",
                                  "groupName": "Produce",
                                  "subcategories": ["Mint"],
                                  "enabled": true
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value("Cannot remove subcategory 'Spinach' because products reference it"));

        // Category deletion with products fails -> 409
        mockMvc.perform(delete("/api/admin/categories/" + primaryCat.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Cannot delete category with existing products; disable it instead"));

        // Category deletion also fails -> 409 when a product has inconsistent (otherCat, subUnderTargetCat)
        createProduct("P2 Inconsistent Row", secondaryCat, keptSub, true);
        mockMvc.perform(put("/api/admin/products/" + productId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "P2 Moved Cat",
                                  "categoryId": %d
                                }
                                """.formatted(secondaryCat.getId())))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/admin/categories/" + primaryCat.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Cannot delete category with existing products; disable it instead"));

        // Unreferenced category with unreferenced subcategories deletes cleanly -> 204
        Category emptyCat = createCategory("P2 Empty Category", true);
        Subcategory emptySub = createSubcategory(emptyCat, "Empty Sub", true);
        mockMvc.perform(delete("/api/admin/categories/" + emptyCat.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());
        assertThat(categoryRepository.findById(emptyCat.getId())).isEmpty();
        assertThat(subcategoryRepository.findById(emptySub.getId())).isEmpty();
    }

    @Test
    void publicCatalogExposesRealSoldCountAndConsistentBestsellerSortingOverHttp() throws Exception {
        Market market = createMarket("P3HTTP", "Pune", true);
        Category category = createCategory("P3 Seasonal", true);
        Supplier supplier = createSupplier("P3 Orchards");
        User buyer = userRepository.findByEmailIgnoreCase("admin.ctrl@fresh.in").orElseThrow();

        Product topSeller = createProduct("P3 TopMango", category, null, true);
        Product lowSeller = createProduct("P3 LowMango", category, null, true);
        VendorListing topListing = createListing(topSeller, supplier, market, new BigDecimal("150.00"), 15, true);
        VendorListing lowListing = createListing(lowSeller, supplier, market, new BigDecimal("120.00"), 15, true);

        Order codOrder = new Order();
        codOrder.setOrderNumber("ORD-HTTP-P3-1");
        codOrder.setUser(buyer);
        codOrder.setMarket(market);
        codOrder.setDeliveryFullName("Buyer");
        codOrder.setDeliveryMobileNumber("9876543210");
        codOrder.setDeliveryHouseNo("1");
        codOrder.setDeliveryStreetArea("Camp");
        codOrder.setDeliveryCity("Pune");
        codOrder.setDeliveryState("Maharashtra");
        codOrder.setDeliveryPinCode("411001");
        codOrder.setSubtotal(new BigDecimal("600.00"));
        codOrder.setDeliveryFee(BigDecimal.ZERO);
        codOrder.setDiscountAmount(BigDecimal.ZERO);
        codOrder.setTotalAmount(new BigDecimal("600.00"));
        codOrder.setStatus("PENDING");
        codOrder.setPaymentMethod("COD");
        codOrder.setPaymentStatus("COD_PENDING");

        OrderItem codItem = new OrderItem();
        codItem.setOrder(codOrder);
        codItem.setVendorListing(topListing);
        codItem.setProductName(topSeller.getName());
        codItem.setSupplierName(supplier.getName());
        codItem.setUnit(topListing.getUnit());
        codItem.setQuantity(4);
        codItem.setUnitPrice(topListing.getPrice());
        codItem.setSubtotal(new BigDecimal("600.00"));
        codOrder.getItems().add(codItem);
        orderRepository.saveAndFlush(codOrder);

        Order cancelledOrder = new Order();
        cancelledOrder.setOrderNumber("ORD-HTTP-P3-2");
        cancelledOrder.setUser(buyer);
        cancelledOrder.setMarket(market);
        cancelledOrder.setDeliveryFullName("Buyer");
        cancelledOrder.setDeliveryMobileNumber("9876543210");
        cancelledOrder.setDeliveryHouseNo("1");
        cancelledOrder.setDeliveryStreetArea("Camp");
        cancelledOrder.setDeliveryCity("Pune");
        cancelledOrder.setDeliveryState("Maharashtra");
        cancelledOrder.setDeliveryPinCode("411001");
        cancelledOrder.setSubtotal(new BigDecimal("1080.00"));
        cancelledOrder.setDeliveryFee(BigDecimal.ZERO);
        cancelledOrder.setDiscountAmount(BigDecimal.ZERO);
        cancelledOrder.setTotalAmount(new BigDecimal("1080.00"));
        cancelledOrder.setStatus("CANCELLED");
        cancelledOrder.setPaymentMethod("COD");
        cancelledOrder.setPaymentStatus("COD_PENDING");

        OrderItem cancelledItem = new OrderItem();
        cancelledItem.setOrder(cancelledOrder);
        cancelledItem.setVendorListing(lowListing);
        cancelledItem.setProductName(lowSeller.getName());
        cancelledItem.setSupplierName(supplier.getName());
        cancelledItem.setUnit(lowListing.getUnit());
        cancelledItem.setQuantity(9);
        cancelledItem.setUnitPrice(lowListing.getPrice());
        cancelledItem.setSubtotal(new BigDecimal("1080.00"));
        cancelledOrder.getItems().add(cancelledItem);
        orderRepository.saveAndFlush(cancelledOrder);

        for (String sortMode : new String[]{"bestseller", "popular"}) {
            mockMvc.perform(get("/api/products")
                            .param("marketId", String.valueOf(market.getId()))
                            .param("sort", sortMode))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content", hasSize(2)))
                    .andExpect(jsonPath("$.content[0].id").value(topSeller.getId()))
                    .andExpect(jsonPath("$.content[0].soldCount").value(4))
                    .andExpect(jsonPath("$.content[1].id").value(lowSeller.getId()))
                    .andExpect(jsonPath("$.content[1].soldCount").value(0));
        }
    }

    @Test
    void adminStoreSettingsPreservesCutoffWhenOmittedAndValidatesExplicitRange() throws Exception {
        String adminToken = loginAsAdmin();

        mockMvc.perform(put("/api/admin/settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "storeName": "Fresh.in Market",
                                  "supportEmail": "help@fresh.in",
                                  "supportPhone": "1800-120-9999",
                                  "gstNumber": "36AAACF1234K1Z5",
                                  "freeDeliveryThreshold": 349.00,
                                  "standardDeliveryFee": 29.00,
                                  "sameDayCutoffHour": 17
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeName").value("Fresh.in Market"))
                .andExpect(jsonPath("$.sameDayCutoffHour").value(17));

        mockMvc.perform(put("/api/admin/settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "storeName": "Fresh.in Express",
                                  "supportEmail": "express@fresh.in",
                                  "supportPhone": "1800-120-8888",
                                  "gstNumber": "36AAACF1234K1Z6",
                                  "freeDeliveryThreshold": 399.00,
                                  "standardDeliveryFee": 19.00
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeName").value("Fresh.in Express"))
                .andExpect(jsonPath("$.freeDeliveryThreshold").value(399.00))
                .andExpect(jsonPath("$.standardDeliveryFee").value(19.00))
                .andExpect(jsonPath("$.sameDayCutoffHour").value(17));

        mockMvc.perform(put("/api/admin/settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "storeName": "Fresh.in Express",
                                  "freeDeliveryThreshold": 399.00,
                                  "standardDeliveryFee": 19.00,
                                  "sameDayCutoffHour": 25
                                }
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/admin/settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "storeName": "",
                                  "freeDeliveryThreshold": 399.00,
                                  "standardDeliveryFee": 19.00
                                }
                                """))
                .andExpect(status().isBadRequest());
    }

    private String loginAsAdmin() throws Exception {
        MvcResult adminLoginRes = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "emailOrMobile": "admin.ctrl@fresh.in",
                                  "password": "AdminPass123"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();
        return readJson(adminLoginRes).get("token").asText();
    }

    private Market createMarket(String code, String name, boolean active) {
        Market m = new Market();
        m.setCode(code);
        m.setName(name);
        m.setLabel(name);
        m.setHubName(name + " Hub");
        m.setCity(name);
        m.setState("State");
        m.setPincode("500001");
        m.setActive(active);
        return marketRepository.save(m);
    }

    private Category createCategory(String name, boolean enabled) {
        Category c = new Category();
        c.setName(name);
        c.setGroupName(name);
        c.setEnabled(enabled);
        return categoryRepository.save(c);
    }

    private Subcategory createSubcategory(Category category, String name, boolean enabled) {
        Subcategory s = new Subcategory();
        s.setCategory(category);
        s.setName(name);
        s.setEnabled(enabled);
        return subcategoryRepository.save(s);
    }

    private Supplier createSupplier(String name) {
        Supplier s = new Supplier();
        s.setName(name);
        s.setActive(true);
        return supplierRepository.save(s);
    }

    private Product createProduct(String name, Category category, Subcategory subcategory, boolean active) {
        Product p = new Product();
        p.setName(name);
        p.setCategory(category);
        p.setSubcategory(subcategory);
        p.setActive(active);
        return productRepository.save(p);
    }

    private VendorListing createListing(
            Product product,
            Supplier supplier,
            Market market,
            BigDecimal price,
            int stock,
            boolean available) {
        VendorListing vl = new VendorListing();
        vl.setProduct(product);
        vl.setSupplier(supplier);
        vl.setMarket(market);
        vl.setPrice(price);
        vl.setUnit("1 kg");
        vl.setStockQuantity(stock);
        vl.setLowStockThreshold(5);
        vl.setAvailable(available);
        return vendorListingRepository.save(vl);
    }

    private JsonNode readJson(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
