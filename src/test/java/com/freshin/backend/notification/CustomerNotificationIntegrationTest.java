package com.freshin.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freshin.backend.config.NotificationProperties;
import com.freshin.backend.entity.Address;
import com.freshin.backend.entity.Cart;
import com.freshin.backend.entity.CartItem;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.CustomerNotificationPreference;
import com.freshin.backend.entity.DeliveryPartner;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Notification;
import com.freshin.backend.entity.NotificationChannel;
import com.freshin.backend.entity.NotificationDelivery;
import com.freshin.backend.entity.NotificationDeliveryStatus;
import com.freshin.backend.entity.NotificationType;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.Payment;
import com.freshin.backend.entity.Product;
import com.freshin.backend.entity.Role;
import com.freshin.backend.entity.Supplier;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.UserRole;
import com.freshin.backend.entity.UserRoleId;
import com.freshin.backend.entity.VendorListing;
import com.freshin.backend.payment.gateway.CashfreePaymentGatewayClient;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayCreateOrderRequest;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayOrderSession;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayOrderStatus;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayPaymentAttemptData;
import com.freshin.backend.repository.AddressRepository;
import com.freshin.backend.repository.CartItemRepository;
import com.freshin.backend.repository.CartRepository;
import com.freshin.backend.repository.CategoryRepository;
import com.freshin.backend.repository.CustomerNotificationPreferenceRepository;
import com.freshin.backend.repository.DeliveryPartnerRepository;
import com.freshin.backend.repository.InventoryMovementRepository;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.NotificationDeliveryRepository;
import com.freshin.backend.repository.NotificationRepository;
import com.freshin.backend.repository.OrderDeliveryRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.OrderStatusHistoryRepository;
import com.freshin.backend.repository.PaymentAttemptRepository;
import com.freshin.backend.repository.PaymentRepository;
import com.freshin.backend.repository.PaymentWebhookEventRepository;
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
@TestPropertySource(properties = {
        "app.payment.gateway-provider=CASHFREE",
        "app.payment.environment=SANDBOX",
        "app.payment.gateway-key-id=test-cashfree-id",
        "app.payment.gateway-key-secret=test-cashfree-secret",
        "app.notifications.async-dispatch=false",
        "app.notifications.max-retries=3",
        "app.notifications.initial-retry-delay-seconds=1",
        "app.notifications.retry-backoff-multiplier=2"
})
class CustomerNotificationIntegrationTest {

    @Autowired
    private WebApplicationContext context;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired
    private JwtService jwtService;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private NotificationProperties notificationProperties;
    @Autowired
    private NotificationDispatcher notificationDispatcher;
    @Autowired
    private NotificationRepository notificationRepository;
    @Autowired
    private NotificationDeliveryRepository notificationDeliveryRepository;
    @Autowired
    private CustomerNotificationPreferenceRepository preferenceRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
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
    private AddressRepository addressRepository;
    @Autowired
    private CartRepository cartRepository;
    @Autowired
    private CartItemRepository cartItemRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private OrderDeliveryRepository orderDeliveryRepository;
    @Autowired
    private DeliveryPartnerRepository deliveryPartnerRepository;
    @Autowired
    private OrderStatusHistoryRepository orderStatusHistoryRepository;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private PaymentAttemptRepository paymentAttemptRepository;
    @Autowired
    private PaymentWebhookEventRepository paymentWebhookEventRepository;
    @Autowired
    private InventoryMovementRepository inventoryMovementRepository;

    @MockitoSpyBean
    private MockSmsProviderClient mockSmsProviderClient;
    @MockitoSpyBean
    private MockWhatsAppProviderClient mockWhatsAppProviderClient;
    @MockitoSpyBean
    private CashfreePaymentGatewayClient cashfreeGatewayClient;

    private MockMvc mockMvc;
    private Market market;
    private VendorListing listing;
    private User customerA;
    private User customerB;
    private User adminUser;
    private Address customerAAddress;
    private String customerAToken;
    private String customerBToken;
    private String adminToken;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        notificationProperties.getInApp().setEnabled(true);
        notificationProperties.getSms().setEnabled(true);
        notificationProperties.getSms().setProvider("mock");
        notificationProperties.getWhatsapp().setEnabled(true);
        notificationProperties.getWhatsapp().setProvider("mock");

        market = new Market();
        market.setCode("NTF");
        market.setName("Hyderabad");
        market.setLabel("Hyderabad, Telangana");
        market.setHubName("Bowenpally Hub");
        market.setCity("Hyderabad");
        market.setState("Telangana");
        market.setPincode("500009");
        market.setActive(true);
        market = marketRepository.save(market);

        Category category = new Category();
        category.setName("Notify Fruits");
        category.setEnabled(true);
        category = categoryRepository.save(category);

        Product product = new Product();
        product.setName("Notify Mango");
        product.setCategory(category);
        product.setActive(true);
        product = productRepository.save(product);

        Supplier supplier = new Supplier();
        supplier.setName("Fresh Orchards");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        listing = new VendorListing();
        listing.setProduct(product);
        listing.setSupplier(supplier);
        listing.setMarket(market);
        listing.setPrice(new BigDecimal("150.00"));
        listing.setUnit("1 kg");
        listing.setStockQuantity(25);
        listing.setAvailable(true);
        listing = vendorListingRepository.save(listing);

        customerA = createUser("Asha Customer", "asha.notif@fresh.in", "9876591001", "CUSTOMER");
        customerB = createUser("Bharat Customer", "bharat.notif@fresh.in", "9876591002", "CUSTOMER");
        adminUser = createUser("Admin Ops", "admin.notif@fresh.in", "9876591003", "ADMIN");

        customerAAddress = new Address();
        customerAAddress.setUser(customerA);
        customerAAddress.setFullName(customerA.getFullName());
        customerAAddress.setMobileNumber(customerA.getMobile());
        customerAAddress.setHouseNo("12-B");
        customerAAddress.setStreetArea("Madhapur Main Road");
        customerAAddress.setCity("Hyderabad");
        customerAAddress.setState("Telangana");
        customerAAddress.setPinCode("500081");
        customerAAddress.setLabel("Home");
        customerAAddress.setIsDefault(true);
        customerAAddress = addressRepository.save(customerAAddress);

        customerAToken = issueToken(customerA, "CUSTOMER");
        customerBToken = issueToken(customerB, "CUSTOMER");
        adminToken = issueToken(adminUser, "ADMIN");
    }

    @AfterEach
    void cleanup() {
        reset(mockSmsProviderClient, mockWhatsAppProviderClient, cashfreeGatewayClient);
        notificationDeliveryRepository.deleteAll();
        notificationRepository.deleteAll();
        preferenceRepository.deleteAll();
        paymentWebhookEventRepository.deleteAll();
        paymentAttemptRepository.deleteAll();
        paymentRepository.deleteAll();
        orderDeliveryRepository.deleteAll();
        orderStatusHistoryRepository.deleteAll();
        orderRepository.deleteAll();
        deliveryPartnerRepository.deleteAll();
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
    void inAppNotificationsSupportPaginationUnreadCountMarkReadMarkAllReadAndStrictIsolation()
            throws Exception {
        mockMvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isForbidden());

        createNotificationDirect(customerA, "EVENT:A:1", NotificationType.ORDER_PLACED, "First", "First msg", false);
        createNotificationDirect(customerA, "EVENT:A:2", NotificationType.PAYMENT_SUCCESS, "Second", "Second msg", false);
        createNotificationDirect(customerA, "EVENT:A:3", NotificationType.ORDER_DELIVERED, "Third", "Third msg", false);
        Notification bNotif = createNotificationDirect(
                customerB, "EVENT:B:1", NotificationType.ORDER_PLACED, "Other", "Other msg", false);

        mockMvc.perform(get("/api/notifications/unread-count")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(3));

        MvcResult page0 = mockMvc.perform(get("/api/notifications?page=0&size=2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", Matchers.hasSize(2)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.content[0].title").value("Third"))
                .andReturn();

        long firstItemId = objectMapper.readTree(page0.getResponse().getContentAsString())
                .get("content").get(0).get("id").asLong();

        // Cross-customer and nonexistent ID access must fail with 404 without mutating state
        mockMvc.perform(patch("/api/notifications/" + bNotif.getId() + "/read")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken))
                .andExpect(status().isNotFound());
        assertThat(notificationRepository.findById(bNotif.getId()).orElseThrow().isRead()).isFalse();

        mockMvc.perform(patch("/api/notifications/999999/read")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken))
                .andExpect(status().isNotFound());

        // Mark individual notification as read (idempotent on repeat)
        mockMvc.perform(patch("/api/notifications/" + firstItemId + "/read")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(firstItemId))
                .andExpect(jsonPath("$.read").value(true))
                .andExpect(jsonPath("$.readAt").isNotEmpty());

        mockMvc.perform(get("/api/notifications?unreadOnly=true")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", Matchers.hasSize(2)));

        mockMvc.perform(patch("/api/notifications/read-all")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updatedCount").value(2))
                .andExpect(jsonPath("$.unreadCount").value(0));

        mockMvc.perform(get("/api/notifications/unread-count")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(0));

        assertThat(notificationRepository.findById(bNotif.getId()).orElseThrow().isRead()).isFalse();
    }

    @Test
    void customerPreferencesValidateMobileOperateIndependentlyAndControlChannels() throws Exception {
        // Default: in-app=true, sms=false (opt-in required!), whatsapp=false, updatedAt=null
        assertThat(context.getBeansOfType(NotificationRetryScheduler.class)).isEmpty();
        mockMvc.perform(get("/api/notifications/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inAppEnabled").value(true))
                .andExpect(jsonPath("$.smsEnabled").value(false))
                .andExpect(jsonPath("$.whatsappEnabled").value(false))
                .andExpect(jsonPath("$.mobileAvailable").value(true))
                .andExpect(jsonPath("$.maskedMobile").value("******1001"))
                .andExpect(jsonPath("$.updatedAt").isEmpty());

        // Without explicit SMS/WhatsApp opt-in, valid mobile alone MUST NOT trigger SMS or WhatsApp
        Order defaultOrder = createOrderSkeleton(customerA, "ORD-PREF-DEFAULT");
        notificationDispatcher.processLifecycleEvent(OrderLifecycleNotificationEvent.orderPlaced(defaultOrder));
        verify(mockSmsProviderClient, never()).sendSms(any());
        verify(mockWhatsAppProviderClient, never()).sendTemplateMessage(any());
        List<NotificationDelivery> defaultDeliveries =
                notificationDeliveryRepository.findByOrderIdOrderByCreatedAtDescIdDesc(defaultOrder.getId());
        assertThat(deliveryFor(defaultDeliveries, NotificationChannel.IN_APP).getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.DELIVERED);
        assertThat(deliveryFor(defaultDeliveries, NotificationChannel.SMS).getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.SKIPPED_DISABLED);
        assertThat(deliveryFor(defaultDeliveries, NotificationChannel.WHATSAPP).getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.SKIPPED_DISABLED);

        mockMvc.perform(put("/api/notifications/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        // Customer disables in-app, explicitly opts in to SMS and WhatsApp
        mockMvc.perform(put("/api/notifications/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "inAppEnabled": false,
                                  "smsEnabled": true,
                                  "whatsappEnabled": true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inAppEnabled").value(false))
                .andExpect(jsonPath("$.smsEnabled").value(true))
                .andExpect(jsonPath("$.whatsappEnabled").value(true))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());

        // Partial PATCH must preserve existing explicit choices on unspecified fields
        mockMvc.perform(patch("/api/notifications/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "whatsappEnabled": false
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inAppEnabled").value(false))
                .andExpect(jsonPath("$.smsEnabled").value(true))
                .andExpect(jsonPath("$.whatsappEnabled").value(false));

        // Re-enable WhatsApp for independent channel check
        mockMvc.perform(patch("/api/notifications/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"whatsappEnabled\":true}"))
                .andExpect(status().isOk());

        // User with invalid mobile cannot enable SMS/WhatsApp via preferences API
        User invalidMobileUser = createUser("No Mobile", "nomobile@fresh.in", "12345", "CUSTOMER");
        String invalidMobileToken = issueToken(invalidMobileUser, "CUSTOMER");
        mockMvc.perform(put("/api/notifications/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + invalidMobileToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "smsEnabled": true
                                }
                                """))
                .andExpect(status().isBadRequest());

        // Concurrent first-time preference creation + partial updates must not lose fields or fail uk_cnp_user
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch startLatch = new CountDownLatch(1);
            Callable<Integer> optInSms = () -> {
                startLatch.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(patch("/api/notifications/preferences")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerBToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"smsEnabled\":true}"))
                        .andReturn().getResponse().getStatus();
            };
            Callable<Integer> optInWa = () -> {
                startLatch.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(patch("/api/notifications/preferences")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerBToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"whatsappEnabled\":true}"))
                        .andReturn().getResponse().getStatus();
            };
            Future<Integer> f1 = pool.submit(optInSms);
            Future<Integer> f2 = pool.submit(optInWa);
            startLatch.countDown();
            assertThat(f1.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(f2.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
        mockMvc.perform(get("/api/notifications/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inAppEnabled").value(true))
                .andExpect(jsonPath("$.smsEnabled").value(true))
                .andExpect(jsonPath("$.whatsappEnabled").value(true));

        // Trigger event for customerA: SMS & WhatsApp should still send independently even though in-app is disabled
        Order dummyOrder = createOrderSkeleton(customerA, "ORD-PREF-001");
        notificationDispatcher.processLifecycleEvent(OrderLifecycleNotificationEvent.orderPlaced(dummyOrder));

        assertThat(notificationRepository.countByUserIdAndReadFalse(customerA.getId())).isEqualTo(1L);
        List<NotificationDelivery> deliveries =
                notificationDeliveryRepository.findByOrderIdOrderByCreatedAtDescIdDesc(dummyOrder.getId());
        assertThat(deliveries).hasSize(3);
        assertThat(deliveryFor(deliveries, NotificationChannel.IN_APP).getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.SKIPPED_DISABLED);
        assertThat(deliveryFor(deliveries, NotificationChannel.SMS).getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.ACCEPTED);
        assertThat(deliveryFor(deliveries, NotificationChannel.WHATSAPP).getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.ACCEPTED);
    }

    @Test
    void smsAndWhatsAppSkipMissingInvalidMobileAndDisabledSystemChannelsSafely() {
        User badMobileCustomer = createUser("Bad Phone", "badphone@fresh.in", "1112223334", "CUSTOMER");
        CustomerNotificationPreference waOptIn = new CustomerNotificationPreference();
        waOptIn.setUser(badMobileCustomer);
        waOptIn.setInAppEnabled(true);
        waOptIn.setSmsEnabled(true);
        waOptIn.setWhatsappEnabled(true);
        preferenceRepository.save(waOptIn);

        Order badOrder = createOrderSkeleton(badMobileCustomer, "ORD-BAD-MOB");
        notificationDispatcher.processLifecycleEvent(OrderLifecycleNotificationEvent.orderPlaced(badOrder));

        verify(mockSmsProviderClient, never()).sendSms(any());
        verify(mockWhatsAppProviderClient, never()).sendTemplateMessage(any());
        List<NotificationDelivery> badDeliveries =
                notificationDeliveryRepository.findByOrderIdOrderByCreatedAtDescIdDesc(badOrder.getId());
        assertThat(deliveryFor(badDeliveries, NotificationChannel.IN_APP).getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.DELIVERED);
        assertThat(deliveryFor(badDeliveries, NotificationChannel.SMS).getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.SKIPPED_NO_MOBILE);
        assertThat(deliveryFor(badDeliveries, NotificationChannel.WHATSAPP).getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.SKIPPED_NO_MOBILE);

        // Disable SMS and WhatsApp globally; In-App continues working independently
        notificationProperties.getSms().setEnabled(false);
        notificationProperties.getWhatsapp().setEnabled(false);

        Order disabledOrder = createOrderSkeleton(customerA, "ORD-DIS-001");
        notificationDispatcher.processLifecycleEvent(OrderLifecycleNotificationEvent.orderPlaced(disabledOrder));
        verify(mockSmsProviderClient, never()).sendSms(any());
        verify(mockWhatsAppProviderClient, never()).sendTemplateMessage(any());

        List<NotificationDelivery> disabledDeliveries =
                notificationDeliveryRepository.findByOrderIdOrderByCreatedAtDescIdDesc(disabledOrder.getId());
        assertThat(deliveryFor(disabledDeliveries, NotificationChannel.IN_APP).getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.DELIVERED);
        assertThat(deliveryFor(disabledDeliveries, NotificationChannel.SMS).getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.SKIPPED_DISABLED);
        assertThat(deliveryFor(disabledDeliveries, NotificationChannel.WHATSAPP).getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.SKIPPED_DISABLED);
    }

    @Test
    void providerRetriesTemporaryFailuresUpToMaxAttemptsAndPreventsDuplicateSends() throws Exception {
        // Opt customerA in for WhatsApp too
        mockMvc.perform(put("/api/notifications/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "inAppEnabled": true,
                                  "smsEnabled": true,
                                  "whatsappEnabled": true
                                }
                                """))
                .andExpect(status().isOk());

        AtomicInteger smsCalls = new AtomicInteger();
        doAnswer(invocation -> {
            int attempt = smsCalls.incrementAndGet();
            if (attempt == 1) {
                return ChannelDeliveryOutcome.temporaryFailure("MOCK_SMS", "Simulated gateway 503");
            }
            return ChannelDeliveryOutcome.accepted("MOCK_SMS", "sms_retry_ok");
        }).when(mockSmsProviderClient).sendSms(any());

        doReturn(ChannelDeliveryOutcome.temporaryFailure("MOCK_WHATSAPP", "Simulated WhatsApp outage"))
                .when(mockWhatsAppProviderClient).sendTemplateMessage(any());

        addToCart(customerA, listing, 1);
        MvcResult placeRes = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "notif-retry-order-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "addressId": %d,
                                  "paymentMethod": "COD"
                                }
                                """.formatted(customerAAddress.getId())))
                .andExpect(status().isCreated())
                .andReturn();

        long orderId = objectMapper.readTree(placeRes.getResponse().getContentAsString()).get("id").asLong();

        // Order placement succeeded even while SMS/WhatsApp had temporary provider failures!
        List<NotificationDelivery> afterFirst = notificationDeliveryRepository.findByOrderIdOrderByCreatedAtDescIdDesc(orderId);
        NotificationDelivery smsDelivery = deliveryFor(afterFirst, NotificationChannel.SMS);
        NotificationDelivery waDelivery = deliveryFor(afterFirst, NotificationChannel.WHATSAPP);
        assertThat(smsDelivery.getDeliveryStatus()).isEqualTo(NotificationDeliveryStatus.FAILED);
        assertThat(smsDelivery.getAttemptCount()).isEqualTo(1);
        assertThat(waDelivery.getDeliveryStatus()).isEqualTo(NotificationDeliveryStatus.FAILED);
        assertThat(waDelivery.getAttemptCount()).isEqualTo(1);

        // Retry cycle 1 -> SMS succeeds on attempt 2, WhatsApp remains FAILED on attempt 2
        makeRetryDueNow(smsDelivery.getId());
        makeRetryDueNow(waDelivery.getId());
        notificationDispatcher.retryDueDeliveries();

        smsDelivery = notificationDeliveryRepository.findById(smsDelivery.getId()).orElseThrow();
        waDelivery = notificationDeliveryRepository.findById(waDelivery.getId()).orElseThrow();
        assertThat(smsDelivery.getDeliveryStatus()).isEqualTo(NotificationDeliveryStatus.ACCEPTED);
        assertThat(smsDelivery.getProviderReferenceId()).isEqualTo("sms_retry_ok");
        assertThat(smsDelivery.getAttemptCount()).isEqualTo(2);
        assertThat(waDelivery.getDeliveryStatus()).isEqualTo(NotificationDeliveryStatus.FAILED);
        assertThat(waDelivery.getAttemptCount()).isEqualTo(2);

        // Retry cycle 2 -> SMS is NOT retried again; WhatsApp hits maxAttempts=3 and becomes PERMANENTLY_FAILED
        makeRetryDueNow(waDelivery.getId());
        notificationDispatcher.retryDueDeliveries();
        notificationDispatcher.retryDueDeliveries(); // Extra run must NOT exceed maxAttempts=3

        waDelivery = notificationDeliveryRepository.findById(waDelivery.getId()).orElseThrow();
        assertThat(waDelivery.getDeliveryStatus()).isEqualTo(NotificationDeliveryStatus.PERMANENTLY_FAILED);
        assertThat(waDelivery.getAttemptCount()).isEqualTo(3);
        assertThat(waDelivery.getNextRetryAt()).isNull();
        verify(mockSmsProviderClient, times(2)).sendSms(any());
        verify(mockWhatsAppProviderClient, times(3)).sendTemplateMessage(any());

        // ACCEPTED/DELIVERED rows must never be resent even if dispatchDeliverySafely is invoked directly
        assertThat(notificationDispatcher.dispatchDeliverySafely(smsDelivery.getId(), null, null)).isFalse();
        verify(mockSmsProviderClient, times(2)).sendSms(any());

        // Idempotent replay of the exact same order placement must NOT create duplicate notifications
        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .header("Idempotency-Key", "notif-retry-order-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "addressId": %d,
                                  "paymentMethod": "COD"
                                }
                                """.formatted(customerAAddress.getId())))
                .andExpect(status().isOk());

        assertThat(notificationRepository.countByUserIdAndReadFalse(customerA.getId())).isEqualTo(1L);
    }

    @Test
    void concurrentRetryWorkersAndCrashRecoveryPreventDuplicatesAndRecoverStaleQueuedAndExpiredLeases()
            throws Exception {
        CustomerNotificationPreference pref = new CustomerNotificationPreference();
        pref.setUser(customerA);
        pref.setInAppEnabled(true);
        pref.setSmsEnabled(true);
        pref.setWhatsappEnabled(false);
        preferenceRepository.saveAndFlush(pref);

        Order order = createOrderSkeleton(customerA, "ORD-CONC-RETRY");

        // 1) Concurrent retry workers on the same FAILED row -> provider invoked ONCE
        NotificationDelivery failedRow = new NotificationDelivery();
        failedRow.setUser(customerA);
        failedRow.setOrder(order);
        failedRow.setEventKey("CONC_RETRY:1");
        failedRow.setNotificationType(NotificationType.ORDER_PLACED);
        failedRow.setChannel(NotificationChannel.SMS);
        failedRow.setDeliveryStatus(NotificationDeliveryStatus.FAILED);
        failedRow.setAttemptCount(1);
        failedRow.setMaxAttempts(3);
        failedRow.setProviderName("MOCK_SMS");
        failedRow.setNextRetryAt(LocalDateTime.now().minusSeconds(10));
        failedRow = notificationDeliveryRepository.saveAndFlush(failedRow);

        CountDownLatch enteredProvider = new CountDownLatch(1);
        CountDownLatch releaseProvider = new CountDownLatch(1);
        doAnswer(inv -> {
            enteredProvider.countDown();
            releaseProvider.await(5, TimeUnit.SECONDS);
            return ChannelDeliveryOutcome.accepted("MOCK_SMS", "conc_ok");
        }).when(mockSmsProviderClient).sendSms(any());

        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            long targetId = failedRow.getId();
            Future<Boolean> w1 = pool.submit(() -> notificationDispatcher.dispatchDeliverySafely(targetId, null, null, false));
            assertThat(enteredProvider.await(5, TimeUnit.SECONDS)).isTrue();
            Future<Boolean> w2 = pool.submit(() -> notificationDispatcher.dispatchDeliverySafely(targetId, null, null, false));
            Future<Boolean> w3 = pool.submit(() -> notificationDispatcher.dispatchDeliverySafely(targetId, null, null, false));
            assertThat(w2.get(5, TimeUnit.SECONDS)).isFalse();
            assertThat(w3.get(5, TimeUnit.SECONDS)).isFalse();
            releaseProvider.countDown();
            assertThat(w1.get(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        verify(mockSmsProviderClient, times(1)).sendSms(any());
        failedRow = notificationDeliveryRepository.findById(failedRow.getId()).orElseThrow();
        assertThat(failedRow.getDeliveryStatus()).isEqualTo(NotificationDeliveryStatus.ACCEPTED);
        assertThat(failedRow.getAttemptCount()).isEqualTo(2);

        reset(mockSmsProviderClient);

        // 2) Stale QUEUED row (older than staleQueuedSeconds) is recovered; fresh QUEUED row is untouched
        NotificationDelivery staleQueued = new NotificationDelivery();
        staleQueued.setUser(customerA);
        staleQueued.setOrder(order);
        staleQueued.setEventKey("STALE_QUEUED:1");
        staleQueued.setNotificationType(NotificationType.ORDER_PLACED);
        staleQueued.setChannel(NotificationChannel.SMS);
        staleQueued.setDeliveryStatus(NotificationDeliveryStatus.QUEUED);
        staleQueued.setAttemptCount(0);
        staleQueued.setMaxAttempts(3);
        staleQueued.setProviderName("MOCK_SMS");
        staleQueued.setCreatedAt(LocalDateTime.now().minusSeconds(600));
        staleQueued = notificationDeliveryRepository.saveAndFlush(staleQueued);

        NotificationDelivery freshQueued = new NotificationDelivery();
        freshQueued.setUser(customerA);
        freshQueued.setOrder(order);
        freshQueued.setEventKey("FRESH_QUEUED:1");
        freshQueued.setNotificationType(NotificationType.ORDER_PLACED);
        freshQueued.setChannel(NotificationChannel.SMS);
        freshQueued.setDeliveryStatus(NotificationDeliveryStatus.QUEUED);
        freshQueued.setAttemptCount(0);
        freshQueued.setMaxAttempts(3);
        freshQueued.setProviderName("MOCK_SMS");
        freshQueued = notificationDeliveryRepository.saveAndFlush(freshQueued);

        // 3) Crashed DISPATCHING leases: recoverable (< maxAttempts) vs exhausted (>= maxAttempts)
        NotificationDelivery crashedRecoverable = new NotificationDelivery();
        crashedRecoverable.setUser(customerA);
        crashedRecoverable.setOrder(order);
        crashedRecoverable.setEventKey("CRASH_REC:1");
        crashedRecoverable.setNotificationType(NotificationType.ORDER_PLACED);
        crashedRecoverable.setChannel(NotificationChannel.SMS);
        crashedRecoverable.setDeliveryStatus(NotificationDeliveryStatus.DISPATCHING);
        crashedRecoverable.setAttemptCount(1);
        crashedRecoverable.setMaxAttempts(3);
        crashedRecoverable.setProviderName("MOCK_SMS");
        crashedRecoverable.setNextRetryAt(LocalDateTime.now().minusSeconds(5));
        crashedRecoverable = notificationDeliveryRepository.saveAndFlush(crashedRecoverable);

        NotificationDelivery crashedExhausted = new NotificationDelivery();
        crashedExhausted.setUser(customerA);
        crashedExhausted.setOrder(order);
        crashedExhausted.setEventKey("CRASH_EXH:1");
        crashedExhausted.setNotificationType(NotificationType.ORDER_PLACED);
        crashedExhausted.setChannel(NotificationChannel.SMS);
        crashedExhausted.setDeliveryStatus(NotificationDeliveryStatus.DISPATCHING);
        crashedExhausted.setAttemptCount(3);
        crashedExhausted.setMaxAttempts(3);
        crashedExhausted.setProviderName("MOCK_SMS");
        crashedExhausted.setNextRetryAt(LocalDateTime.now().minusSeconds(5));
        crashedExhausted = notificationDeliveryRepository.saveAndFlush(crashedExhausted);

        int processed = notificationDispatcher.retryDueDeliveries();
        assertThat(processed).isEqualTo(2);

        assertThat(notificationDeliveryRepository.findById(staleQueued.getId()).orElseThrow().getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.ACCEPTED);
        assertThat(notificationDeliveryRepository.findById(freshQueued.getId()).orElseThrow().getDeliveryStatus())
                .isEqualTo(NotificationDeliveryStatus.QUEUED);
        NotificationDelivery recAfter = notificationDeliveryRepository.findById(crashedRecoverable.getId()).orElseThrow();
        assertThat(recAfter.getDeliveryStatus()).isEqualTo(NotificationDeliveryStatus.ACCEPTED);
        assertThat(recAfter.getAttemptCount()).isEqualTo(2);
        NotificationDelivery exhAfter = notificationDeliveryRepository.findById(crashedExhausted.getId()).orElseThrow();
        assertThat(exhAfter.getDeliveryStatus()).isEqualTo(NotificationDeliveryStatus.PERMANENTLY_FAILED);
        assertThat(exhAfter.getNextRetryAt()).isNull();
    }

    @Test
    void lifecycleEventsCoverOrderPaymentDispatchDeliveredCancelAndIgnoreRolledBackTransactions()
            throws Exception {
        // Rolled-back checkout (insufficient stock -> 409) must NOT create any notification
        addToCart(customerA, listing, 100);
        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "addressId": %d,
                                  "paymentMethod": "UPI"
                                }
                                """.formatted(customerAAddress.getId())))
                .andExpect(status().isConflict());
        assertThat(notificationRepository.findByUserIdWithOrder(
                customerA.getId(), org.springframework.data.domain.PageRequest.of(0, 20)).getContent()).isEmpty();
        verifyNoInteractions(mockSmsProviderClient, mockWhatsAppProviderClient);

        // Reset cart to valid quantity and place online order
        cartItemRepository.deleteAll();
        addToCart(customerA, listing, 2);

        MvcResult orderResult = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "addressId": %d,
                                  "paymentMethod": "UPI"
                                }
                                """.formatted(customerAAddress.getId())))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode orderJson = objectMapper.readTree(orderResult.getResponse().getContentAsString());
        long orderId = orderJson.get("id").asLong();
        String orderNumber = orderJson.get("orderNumber").asText();

        // Initiate Cashfree session
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            return new GatewayOrderSession(
                    "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_999",
                    "session_secret_abc", "ACTIVE", req.amount(), "INR", LocalDateTime.now().plusMinutes(30));
        }).when(cashfreeGatewayClient).createOrder(any());

        MvcResult initRes = mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "orderId": %d,
                                  "paymentMethod": "UPI",
                                  "upiId": "asha@oksbi"
                                }
                                """.formatted(orderId)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode paymentJson = objectMapper.readTree(initRes.getResponse().getContentAsString());
        long paymentId = paymentJson.get("id").asLong();
        String gatewayOrderId = paymentJson.get("gatewayOrderId").asText();

        // 1) Confirmed payment failure -> PAYMENT_FAILED notification
        doReturn(new GatewayOrderStatus(
                gatewayOrderId, "cf_999", "session_secret_abc", "ACTIVE", new BigDecimal("300.00"), "INR",
                LocalDateTime.now().plusMinutes(25))).when(cashfreeGatewayClient).fetchOrder(gatewayOrderId);
        doReturn(List.of(new GatewayPaymentAttemptData(
                gatewayOrderId, "cf_pay_fail_1", "FAILED", new BigDecimal("300.00"), "INR",
                "upi", "{\"upi\":\"masked\"}", null, "BANK_DECLINE", "Declined", "Insufficient funds",
                "bank", "Payment failed", LocalDateTime.now(), LocalDateTime.now())))
                .when(cashfreeGatewayClient).fetchOrderPayments(gatewayOrderId);

        mockMvc.perform(post("/api/payments/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentId\":" + paymentId + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"));

        // Repeating verify for same failed attempt must NOT duplicate PAYMENT_FAILED
        mockMvc.perform(post("/api/payments/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentId\":" + paymentId + "}"))
                .andExpect(status().isOk());

        // 2) Payment retry succeeds -> PAYMENT_SUCCESS notification (verify message leaks no UPI/secret!)
        doReturn(new GatewayOrderStatus(
                gatewayOrderId, "cf_999", "session_secret_abc", "PAID", new BigDecimal("300.00"), "INR",
                LocalDateTime.now().plusMinutes(25))).when(cashfreeGatewayClient).fetchOrder(gatewayOrderId);
        doReturn(List.of(new GatewayPaymentAttemptData(
                gatewayOrderId, "cf_pay_ok_2", "SUCCESS", new BigDecimal("300.00"), "INR",
                "upi", "{\"upi\":\"asha@oksbi\"}", "UTR123456", null, null, null,
                null, "Transaction success", LocalDateTime.now(), LocalDateTime.now())))
                .when(cashfreeGatewayClient).fetchOrderPayments(gatewayOrderId);

        mockMvc.perform(post("/api/payments/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentId\":" + paymentId + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));

        // 3) Invalid status transition rolls back -> no notification
        mockMvc.perform(patch("/api/admin/orders/" + orderId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DELIVERED\"}"))
                .andExpect(status().isBadRequest());

        // 4) Admin dispatches order -> ORDER_DISPATCHED, then delivery service IN_TRANSIT must not duplicate
        DeliveryPartner partner = new DeliveryPartner();
        partner.setName("Ravi Courier");
        partner.setPhone("9876500111");
        partner.setStatus("AVAILABLE");
        partner = deliveryPartnerRepository.save(partner);

        mockMvc.perform(patch("/api/admin/orders/" + orderId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"OUT_FOR_DELIVERY\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/admin/delivery/orders/" + orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deliveryPartnerId\":" + partner.getId() + ",\"status\":\"IN_TRANSIT\"}"))
                .andExpect(status().isOk());

        // 5) Delivery service marks DELIVERED -> ORDER_DELIVERED
        mockMvc.perform(patch("/api/admin/delivery/orders/" + orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DELIVERED\"}"))
                .andExpect(status().isOk());

        // 6) Place and cancel a second order -> ORDER_PLACED + ORDER_CANCELLED
        addToCart(customerA, listing, 1);
        MvcResult secondOrderRes = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "addressId": %d,
                                  "paymentMethod": "COD"
                                }
                                """.formatted(customerAAddress.getId())))
                .andExpect(status().isCreated())
                .andReturn();
        long secondOrderId = objectMapper.readTree(secondOrderRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/orders/" + secondOrderId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Changed plans\"}"))
                .andExpect(status().isOk());

        List<Notification> allNotifications = notificationRepository.findByUserIdWithOrder(
                customerA.getId(), org.springframework.data.domain.PageRequest.of(0, 20)).getContent();
        assertThat(allNotifications)
                .extracting(Notification::getType)
                .containsExactlyInAnyOrder(
                        NotificationType.ORDER_PLACED,
                        NotificationType.PAYMENT_FAILED,
                        NotificationType.PAYMENT_SUCCESS,
                        NotificationType.ORDER_DISPATCHED,
                        NotificationType.ORDER_DELIVERED,
                        NotificationType.ORDER_PLACED,
                        NotificationType.ORDER_CANCELLED);

        Notification paymentNotif = allNotifications.stream()
                .filter(n -> n.getType() == NotificationType.PAYMENT_SUCCESS)
                .findFirst().orElseThrow();
        assertThat(paymentNotif.getMessage())
                .contains(orderNumber)
                .doesNotContain("asha@oksbi")
                .doesNotContain("UTR123456")
                .doesNotContain("session_secret");

        mockMvc.perform(get("/v3/api-docs/customer-and-public"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/notifications']").exists())
                .andExpect(jsonPath("$.paths['/api/notifications/unread-count']").exists())
                .andExpect(jsonPath("$.paths['/api/notifications/{id}/read']").exists())
                .andExpect(jsonPath("$.paths['/api/notifications/read-all']").exists())
                .andExpect(jsonPath("$.paths['/api/notifications/preferences']").exists());
    }

    private void makeRetryDueNow(Long deliveryId) {
        NotificationDelivery delivery = notificationDeliveryRepository.findById(deliveryId).orElseThrow();
        delivery.setNextRetryAt(LocalDateTime.now().minusSeconds(5));
        notificationDeliveryRepository.saveAndFlush(delivery);
    }

    private NotificationDelivery deliveryFor(List<NotificationDelivery> list, NotificationChannel channel) {
        return list.stream()
                .filter(d -> d.getChannel() == channel)
                .findFirst()
                .orElseThrow();
    }

    private Notification createNotificationDirect(
            User user,
            String eventKey,
            NotificationType type,
            String title,
            String message,
            boolean read) {
        Notification notif = new Notification();
        notif.setUser(user);
        notif.setEventKey(eventKey);
        notif.setType(type);
        notif.setTitle(title);
        notif.setMessage(message);
        notif.setRead(read);
        return notificationRepository.saveAndFlush(notif);
    }

    private Order createOrderSkeleton(User user, String orderNumber) {
        Order order = new Order();
        order.setOrderNumber(orderNumber);
        order.setUser(user);
        order.setMarket(market);
        order.setDeliveryFullName(user.getFullName());
        order.setDeliveryMobileNumber(user.getMobile());
        order.setDeliveryHouseNo("10");
        order.setDeliveryStreetArea("Road 1");
        order.setDeliveryCity("Hyderabad");
        order.setDeliveryState("Telangana");
        order.setDeliveryPinCode("500081");
        order.setSubtotal(new BigDecimal("150.00"));
        order.setDeliveryFee(BigDecimal.ZERO);
        order.setDiscountAmount(BigDecimal.ZERO);
        order.setTotalAmount(new BigDecimal("150.00"));
        order.setStatus("PENDING");
        order.setPaymentMethod("COD");
        order.setPaymentStatus("COD_PENDING");
        return orderRepository.saveAndFlush(order);
    }

    private User createUser(String fullName, String email, String mobile, String roleName) {
        Role role = roleRepository.findByNameIgnoreCase(roleName)
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName(roleName);
                    r.setDescription(roleName + " role");
                    return roleRepository.save(r);
                });
        User user = new User();
        user.setFullName(fullName);
        user.setEmail(email);
        user.setMobile(mobile);
        user.setPassword(passwordEncoder.encode("FreshPass123"));
        user.setStatus("ACTIVE");
        user = userRepository.save(user);

        UserRole userRole = new UserRole();
        userRole.setId(new UserRoleId(user.getId(), role.getId()));
        userRole.setUser(user);
        userRole.setRole(role);
        userRoleRepository.save(userRole);
        return user;
    }

    private String issueToken(User user, String roleName) {
        CustomUserDetails details = new CustomUserDetails(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getMobile(),
                user.getPassword(),
                user.getStatus(),
                user.getTokenVersion(),
                List.of(new SimpleGrantedAuthority("ROLE_" + roleName)));
        return jwtService.generateToken(details);
    }

    private void addToCart(User user, VendorListing vendorListing, int quantity) {
        Cart cart = cartRepository.findByUserId(user.getId()).orElseGet(() -> {
            Cart created = new Cart();
            created.setUser(user);
            return cartRepository.save(created);
        });
        CartItem item = new CartItem();
        item.setCart(cart);
        item.setVendorListing(vendorListing);
        item.setQuantity(quantity);
        cartItemRepository.save(item);
    }
}
