package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import jakarta.persistence.EntityManager;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freshin.backend.dto.requestDTO.LoginRequestDTO;
import com.freshin.backend.dto.requestDTO.PaymentRequestDTO;
import com.freshin.backend.dto.responseDTO.PaymentResponseDTO;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.OrderDelivery;
import com.freshin.backend.entity.OrderItem;
import com.freshin.backend.entity.OrderStatusHistory;
import com.freshin.backend.entity.Payment;
import com.freshin.backend.entity.PaymentAttempt;
import com.freshin.backend.entity.PaymentWebhookEvent;
import com.freshin.backend.entity.Product;
import com.freshin.backend.entity.Role;
import com.freshin.backend.entity.Subcategory;
import com.freshin.backend.entity.Supplier;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.UserRole;
import com.freshin.backend.entity.UserRoleId;
import com.freshin.backend.entity.VendorListing;
import com.freshin.backend.exception.PaymentProcessingException;
import com.freshin.backend.payment.gateway.CashfreePaymentGatewayClient;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayCreateOrderRequest;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayOrderSession;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayOrderStatus;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayPaymentAttemptData;
import com.freshin.backend.payment.gateway.PaymentGatewayProperties;
import com.freshin.backend.repository.CategoryRepository;
import com.freshin.backend.repository.DeliveryPartnerRepository;
import com.freshin.backend.repository.InventoryMovementRepository;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.OrderDeliveryRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.OrderStatusHistoryRepository;
import com.freshin.backend.repository.PaymentAttemptRepository;
import com.freshin.backend.repository.PaymentRepository;
import com.freshin.backend.repository.PaymentWebhookEventRepository;
import com.freshin.backend.repository.ProductRepository;
import com.freshin.backend.repository.RoleRepository;
import com.freshin.backend.repository.SubcategoryRepository;
import com.freshin.backend.repository.SupplierRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.UserRoleRepository;
import com.freshin.backend.repository.VendorListingRepository;
import com.freshin.backend.security.CustomUserDetails;
import com.freshin.backend.security.SecurityUtils;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
    "app.payment.gateway-provider=CASHFREE",
    "app.payment.environment=SANDBOX",
    "app.payment.gateway-key-id=CF_SANDBOX_KEY_ID",
    "app.payment.gateway-key-secret=cf_sandbox_secret_for_integration_tests",
    "app.payment.webhook-secret=",
    "app.payment.cashfree.base-url=https://sandbox.cashfree.com/pg",
    "app.payment.cashfree.api-version=2025-01-01"
})
class CashfreePaymentIntegrationTest {

    private static final String TEST_SECRET = "cf_sandbox_secret_for_integration_tests";

    @Autowired
    private WebApplicationContext context;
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
    private SubcategoryRepository subcategoryRepository;
    @Autowired
    private SupplierRepository supplierRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private VendorListingRepository vendorListingRepository;
    @Autowired
    private InventoryMovementRepository inventoryMovementRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private OrderDeliveryRepository orderDeliveryRepository;
    @Autowired
    private OrderStatusHistoryRepository orderStatusHistoryRepository;
    @Autowired
    private DeliveryPartnerRepository deliveryPartnerRepository;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private PaymentAttemptRepository paymentAttemptRepository;
    @Autowired
    private PaymentWebhookEventRepository paymentWebhookEventRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private AuthService authService;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private PaymentWebhookService paymentWebhookService;
    @Autowired
    private PaymentGatewayProperties paymentGatewayProperties;
    @Autowired
    private SecurityUtils securityUtils;
    @Autowired
    private TransactionTemplate transactionTemplate;
    @Autowired
    private EntityManager entityManager;

    @MockitoSpyBean
    private CashfreePaymentGatewayClient cashfreeClient;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MockMvc mockMvc;

    private User customer;
    private User intruder;
    private User admin;
    private String customerToken;
    private String intruderToken;
    private String adminToken;
    private VendorListing listing;
    private Order testOrder;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        reset(cashfreeClient);
        cleanupDatabase();

        Role customerRole = ensureRole("CUSTOMER");
        Role adminRole = ensureRole("ADMIN");

        Market market = new Market();
        market.setCode("HYDCFP");
        market.setName("Hyderabad");
        market.setLabel("Hyderabad, Telangana");
        market.setHubName("Bowenpally Hub");
        market.setCity("Hyderabad");
        market.setState("Telangana");
        market.setPincode("500001");
        market.setActive(true);
        market = marketRepository.save(market);

        customer = createUser("Neha Kapoor", "neha.pay@fresh.in", "9876541001", "CustPass12", customerRole);
        intruder = createUser("Other Shopper", "other.pay@fresh.in", "9876541002", "CustPass12", customerRole);
        admin = createUser("Finance Admin", "admin.pay@fresh.in", "9876541003", "AdminPass12", adminRole);

        customerToken = login("neha.pay@fresh.in", "CustPass12", false);
        intruderToken = login("other.pay@fresh.in", "CustPass12", false);
        adminToken = login("admin.pay@fresh.in", "AdminPass12", true);

        Category category = new Category();
        category.setName("Fruits");
        category.setGroupName("Produce");
        category.setEnabled(true);
        category = categoryRepository.save(category);

        Subcategory sub = new Subcategory();
        sub.setName("Mangoes");
        sub.setCategory(category);
        sub = subcategoryRepository.save(sub);

        Supplier supplier = new Supplier();
        supplier.setName("Kollam Orchards");
        supplier.setPhone("9876500111");
        supplier.setActive(true);
        supplier = supplierRepository.save(supplier);

        Product product = new Product();
        product.setName("Alphonso Mango");
        product.setCategory(category);
        product.setSubcategory(sub);
        product.setActive(true);
        product = productRepository.save(product);

        listing = new VendorListing();
        listing.setProduct(product);
        listing.setMarket(market);
        listing.setSupplier(supplier);
        listing.setPrice(new BigDecimal("250.00"));
        listing.setUnit("1 kg");
        listing.setStockQuantity(8);
        listing.setAvailable(true);
        listing = vendorListingRepository.save(listing);

        testOrder = createOrder(customer, market, listing, 2, new BigDecimal("500.00"), "UPI", "PENDING");
    }

    @AfterEach
    void tearDown() {
        cleanupDatabase();
    }

    private void cleanupDatabase() {
        paymentWebhookEventRepository.deleteAll();
        paymentAttemptRepository.deleteAll();
        paymentRepository.deleteAll();
        orderDeliveryRepository.deleteAll();
        orderStatusHistoryRepository.deleteAll();
        inventoryMovementRepository.deleteAll();
        orderRepository.deleteAll();
        deliveryPartnerRepository.deleteAll();
        vendorListingRepository.deleteAll();
        productRepository.deleteAll();
        supplierRepository.deleteAll();
        subcategoryRepository.deleteAll();
        categoryRepository.deleteAll();
        userRoleRepository.deleteAll();
        userRepository.deleteAll();
        marketRepository.deleteAll();
    }

    @Test
    void initiatesReusesSessionEnforcesOwnershipAndValidatesAmountAndCurrency() throws Exception {
        AtomicInteger sessionSeq = new AtomicInteger(1);
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            int seq = sessionSeq.getAndIncrement();
            return new GatewayOrderSession(
                    "CASHFREE",
                    "SANDBOX",
                    req.gatewayOrderId(),
                    "cf_num_" + seq,
                    "session_cf_" + seq,
                    "ACTIVE",
                    req.amount(),
                    "INR",
                    LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());

        // Ownership enforcement
        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + intruderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isForbidden());

        // First initiation creates Cashfree session
        MvcResult firstRes = mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.gatewayName").value("CASHFREE"))
                .andExpect(jsonPath("$.environment").value("SANDBOX"))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.paymentSessionId").value("session_cf_1"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();

        JsonNode firstJson = readJson(firstRes);
        long paymentId = firstJson.get("id").asLong();
        String gatewayOrderId = firstJson.get("gatewayOrderId").asText();

        // Active session reuse avoids creating a duplicate Cashfree order
        doReturn(new GatewayOrderStatus(
                gatewayOrderId, "cf_num_1", "session_cf_1", "ACTIVE",
                new BigDecimal("500.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25)))
                .when(cashfreeClient).fetchOrder(gatewayOrderId);

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(paymentId))
                .andExpect(jsonPath("$.paymentSessionId").value("session_cf_1"));

        verify(cashfreeClient, times(1)).createOrder(any());
        assertThat(paymentRepository.findByOrderIdOrderByCreatedAtDesc(testOrder.getId())).hasSize(1);

        // Amount mismatch rejected cleanly and flagged
        doReturn(new GatewayOrderStatus(
                gatewayOrderId, "cf_num_1", "session_cf_1", "PAID",
                new BigDecimal("1.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25)))
                .when(cashfreeClient).fetchOrder(gatewayOrderId);
        doReturn(List.of()).when(cashfreeClient).fetchOrderPayments(gatewayOrderId);

        mockMvc.perform(post("/api/payments/" + paymentId + "/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isBadRequest());

        Payment flagged = paymentRepository.findById(paymentId).orElseThrow();
        assertThat(flagged.getNeedsReconciliation()).isTrue();
        assertThat(flagged.getStatus()).isEqualTo("PENDING");
        assertThat(orderRepository.findById(testOrder.getId()).orElseThrow().getPaymentStatus()).isEqualTo("PENDING");
    }

    @Test
    void preservesMultipleAttemptsWithinSameSessionAndCreatesNewSessionWhenExpired() throws Exception {
        AtomicInteger sessionSeq = new AtomicInteger(1);
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            int seq = sessionSeq.getAndIncrement();
            return new GatewayOrderSession(
                    "CASHFREE",
                    "SANDBOX",
                    req.gatewayOrderId(),
                    "cf_num_" + seq,
                    "session_cf_" + seq,
                    "ACTIVE",
                    req.amount(),
                    "INR",
                    LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());

        JsonNode p1 = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andReturn());
        long payment1Id = p1.get("id").asLong();
        String gwOrder1 = p1.get("gatewayOrderId").asText();

        // Force local expiry on Payment 1 -> /initiate creates fresh session Payment 2
        Payment stored1 = paymentRepository.findById(payment1Id).orElseThrow();
        stored1.setSessionExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(5));
        paymentRepository.save(stored1);

        JsonNode p2 = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentSessionId").value("session_cf_2"))
                .andReturn());
        long payment2Id = p2.get("id").asLong();
        String gwOrder2 = p2.get("gatewayOrderId").asText();

        assertThat(payment2Id).isNotEqualTo(payment1Id);
        assertThat(paymentRepository.findById(payment1Id).orElseThrow().getStatus()).isEqualTo("EXPIRED");

        // On Session 2: Attempt 1 FAILED, Attempt 2 SUCCESS within the SAME payment_session_id
        doReturn(new GatewayOrderStatus(
                gwOrder2, "cf_num_2", "session_cf_2", "PAID",
                new BigDecimal("500.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(20)))
                .when(cashfreeClient).fetchOrder(gwOrder2);
        doReturn(List.of(
                new GatewayPaymentAttemptData(
                        gwOrder2, "cf_pay_fail_1", "FAILED", new BigDecimal("500.00"), "INR",
                        "upi", "upi:intent", null, "INSUFFICIENT_FUNDS", "Insufficient funds",
                        "insufficient_balance", "customer", "Failed",
                        LocalDateTime.now(ZoneOffset.UTC).minusMinutes(2), LocalDateTime.now(ZoneOffset.UTC).minusMinutes(2)),
                new GatewayPaymentAttemptData(
                        gwOrder2, "cf_pay_ok_2", "SUCCESS", new BigDecimal("500.00"), "INR",
                        "upi", "upi:intent", "UTR554433", null, null, null, null, "Transaction success",
                        LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1), LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1))))
                .when(cashfreeClient).fetchOrderPayments(gwOrder2);

        mockMvc.perform(post("/api/payments/" + payment2Id + "/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.gatewayPaymentId").value("cf_pay_ok_2"))
                .andExpect(jsonPath("$.attempts.length()").value(2));

        List<PaymentAttempt> attempts = paymentAttemptRepository.findByPaymentIdOrderByCreatedAtAsc(payment2Id);
        assertThat(attempts).hasSize(2);
        assertThat(attempts.get(0).getGatewayPaymentId()).isEqualTo("cf_pay_fail_1");
        assertThat(attempts.get(0).getStatus()).isEqualTo("FAILED");
        assertThat(attempts.get(1).getGatewayPaymentId()).isEqualTo("cf_pay_ok_2");
        assertThat(attempts.get(1).getStatus()).isEqualTo("SUCCESS");
        assertThat(attempts.get(1).getBankReference()).isEqualTo("UTR554433");

        Order updatedOrder = orderRepository.findById(testOrder.getId()).orElseThrow();
        assertThat(updatedOrder.getStatus()).isEqualTo("CONFIRMED");
        assertThat(updatedOrder.getPaymentStatus()).isEqualTo("PAID");
    }

    @Test
    void webhookRejectsInvalidSignatureDeduplicatesAndWorksBeforeVerifyAndHandlesUserDroppedRetry() throws Exception {
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            return new GatewayOrderSession(
                    "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_num_wh",
                    "session_cf_wh", "ACTIVE", req.amount(), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());

        JsonNode created = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andReturn());
        long paymentId = created.get("id").asLong();
        String gwOrderId = created.get("gatewayOrderId").asText();

        // Invalid signature rejected 401 and NOT recorded in webhook table
        String droppedPayload = webhookJson("PAYMENT_USER_DROPPED_WEBHOOK", gwOrderId, "cf_pay_drop_1", "USER_DROPPED", "500.00");
        mockMvc.perform(post("/api/payments/webhooks/cashfree")
                        .header("x-webhook-timestamp", String.valueOf(System.currentTimeMillis()))
                        .header("x-webhook-signature", "tampered_signature")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(droppedPayload))
                .andExpect(status().isUnauthorized());
        assertThat(paymentWebhookEventRepository.count()).isZero();

        // Signed USER_DROPPED webhook marks attempt/payment USER_DROPPED without cancelling order
        sendSignedWebhook(droppedPayload)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"));
        assertThat(paymentRepository.findById(paymentId).orElseThrow().getStatus()).isEqualTo("USER_DROPPED");
        assertThat(orderRepository.findById(testOrder.getId()).orElseThrow().getStatus()).isEqualTo("PENDING");

        // Retry /initiate reuses the still-ACTIVE session cleanly
        doReturn(new GatewayOrderStatus(
                gwOrderId, "cf_num_wh", "session_cf_wh", "ACTIVE",
                new BigDecimal("500.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25)))
                .when(cashfreeClient).fetchOrder(gwOrderId);
        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(paymentId))
                .andExpect(jsonPath("$.status").value("PENDING"));

        // Signed PAYMENT_SUCCESS_WEBHOOK arrives BEFORE frontend verify request
        String successPayload = webhookJson("PAYMENT_SUCCESS_WEBHOOK", gwOrderId, "cf_pay_win_2", "SUCCESS", "500.00");
        sendSignedWebhook(successPayload)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"));

        // Duplicate delivery of the exact same webhook is idempotently ignored
        sendSignedWebhook(successPayload)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DUPLICATE_IGNORED"));

        assertThat(paymentWebhookEventRepository.count()).isEqualTo(2L);

        // Frontend calling /verify afterward gets 200 OK PAID idempotently
        doReturn(new GatewayOrderStatus(
                gwOrderId, "cf_num_wh", "session_cf_wh", "PAID",
                new BigDecimal("500.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25)))
                .when(cashfreeClient).fetchOrder(gwOrderId);
        doReturn(List.of(
                new GatewayPaymentAttemptData(
                        gwOrderId, "cf_pay_win_2", "SUCCESS", new BigDecimal("500.00"), "INR",
                        "upi", "upi:intent", "UTR1234", null, null, null, null, "Success",
                        LocalDateTime.now(ZoneOffset.UTC), LocalDateTime.now(ZoneOffset.UTC))))
                .when(cashfreeClient).fetchOrderPayments(gwOrderId);

        mockMvc.perform(get("/api/payments/" + paymentId + "/status?sync=true")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.verified").value(true));
    }

    @Test
    void failedPaymentRetryDuplicateSuccessAcrossSessionsAndLateSuccessAfterCancellation() throws Exception {
        AtomicInteger seq = new AtomicInteger(1);
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            int n = seq.getAndIncrement();
            return new GatewayOrderSession(
                    "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_dup_" + n,
                    "session_dup_" + n, "ACTIVE", req.amount(), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());

        // Create Session 1, fail it, then retry Session 2
        JsonNode p1 = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"CARD\"}"))
                .andExpect(status().isCreated())
                .andReturn());
        long payment1Id = p1.get("id").asLong();
        String gw1 = p1.get("gatewayOrderId").asText();

        String failPayload = webhookJson("PAYMENT_FAILED_WEBHOOK", gw1, "cf_pay_fail_s1", "FAILED", "500.00");
        sendSignedWebhook(failPayload).andExpect(status().isOk());
        assertThat(paymentRepository.findById(payment1Id).orElseThrow().getStatus()).isEqualTo("FAILED");

        // Retry creates Session 2
        JsonNode p2 = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"CARD\"}"))
                .andExpect(status().isCreated())
                .andReturn());
        long payment2Id = p2.get("id").asLong();
        String gw2 = p2.get("gatewayOrderId").asText();

        // Session 2 succeeds -> Order CONFIRMED & PAID
        sendSignedWebhook(webhookJson("PAYMENT_SUCCESS_WEBHOOK", gw2, "cf_pay_ok_s2", "SUCCESS", "500.00"))
                .andExpect(status().isOk());
        assertThat(orderRepository.findById(testOrder.getId()).orElseThrow().getPaymentStatus()).isEqualTo("PAID");

        // Unexpected late success arrives for Session 1 -> Duplicate across sessions flagged PAID_NEEDS_REFUND!
        sendSignedWebhook(webhookJson("PAYMENT_SUCCESS_WEBHOOK", gw1, "cf_pay_late_dup_s1", "SUCCESS", "500.00"))
                .andExpect(status().isOk());

        Payment reloaded1 = paymentRepository.findById(payment1Id).orElseThrow();
        assertThat(reloaded1.getStatus()).isEqualTo("PAID");
        assertThat(reloaded1.getNeedsReconciliation()).isTrue();
        assertThat(orderRepository.findById(testOrder.getId()).orElseThrow().getPaymentStatus())
                .isEqualTo("PAID_NEEDS_REFUND");

        // Separate Order cancelled BEFORE late payment webhook arrives
        Order orderToCancel = createOrder(customer, listing.getMarket(), listing, 1, new BigDecimal("250.00"), "UPI", "PENDING");
        JsonNode cancelPay = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + orderToCancel.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andReturn());
        String cancelGw = cancelPay.get("gatewayOrderId").asText();

        mockMvc.perform(post("/api/orders/" + orderToCancel.getId() + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Changed mind\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        int stockAfterCancel = vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity();

        // Late webhook arrives after cancellation -> MUST stay CANCELLED, stock restored, marked PAID_NEEDS_REFUND
        sendSignedWebhook(webhookJson("PAYMENT_SUCCESS_WEBHOOK", cancelGw, "cf_pay_after_cancel", "SUCCESS", "250.00"))
                .andExpect(status().isOk());

        Order reloadedCancel = orderRepository.findById(orderToCancel.getId()).orElseThrow();
        assertThat(reloadedCancel.getStatus()).isEqualTo("CANCELLED");
        assertThat(reloadedCancel.getPaymentStatus()).isEqualTo("PAID_NEEDS_REFUND");
        assertThat(vendorListingRepository.findById(listing.getId()).orElseThrow().getStockQuantity())
                .isEqualTo(stockAfterCancel);

        // Admin audit endpoints return flagged reconciliation payments and webhook events
        mockMvc.perform(get("/api/admin/payments?needsReconciliation=true")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/admin/payments/webhooks")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4));

        // Customer blocked from admin payment endpoints
        mockMvc.perform(get("/api/admin/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void concurrentCancellationAndPaymentSuccessNeverConfirmCancelledOrderAndAlwaysStayConsistent() throws Exception {
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            return new GatewayOrderSession(
                    "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_race_1",
                    "session_race_1", "ACTIVE", req.amount(), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());

        JsonNode created = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andReturn());
        String gwOrderId = created.get("gatewayOrderId").asText();

        String successPayload = webhookJson("PAYMENT_SUCCESS_WEBHOOK", gwOrderId, "cf_pay_race_1", "SUCCESS", "500.00");

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> cancelTask = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/orders/" + testOrder.getId() + "/cancel")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reason\":\"Race cancel\"}"))
                        .andReturn().getResponse().getStatus();
            };
            Callable<Integer> webhookTask = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return sendSignedWebhook(successPayload).andReturn().getResponse().getStatus();
            };

            Future<Integer> cancelFuture = pool.submit(cancelTask);
            Future<Integer> webhookFuture = pool.submit(webhookTask);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            int cancelStatus = cancelFuture.get(10, TimeUnit.SECONDS);
            int webhookStatus = webhookFuture.get(10, TimeUnit.SECONDS);
            assertThat(cancelStatus).isEqualTo(200);
            assertThat(webhookStatus).isEqualTo(200);

            Order finalOrder = orderRepository.findById(testOrder.getId()).orElseThrow();
            assertThat(finalOrder.getStatus()).isEqualTo("CANCELLED");
            assertThat(finalOrder.getPaymentStatus()).isIn("PAID_NEEDS_REFUND", "REFUND_PENDING");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void codOrderAndDeliverySettlementWorkWithoutCashfreeDependency() throws Exception {
        Order codOrder = createOrder(customer, listing.getMarket(), listing, 1, new BigDecimal("250.00"), "COD", "COD_PENDING");

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + codOrder.getId() + ",\"paymentMethod\":\"COD\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COD_PENDING"))
                .andExpect(jsonPath("$.gatewayName").value("OFFLINE_COD"))
                .andExpect(jsonPath("$.verified").value(false));

        mockMvc.perform(patch("/api/admin/delivery/orders/" + codOrder.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DELIVERED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"));

        Order delivered = orderRepository.findById(codOrder.getId()).orElseThrow();
        assertThat(delivered.getStatus()).isEqualTo("DELIVERED");
        assertThat(delivered.getPaymentStatus()).isEqualTo("PAID");
        assertThat(paymentRepository.findTopByOrderIdOrderByCreatedAtDesc(codOrder.getId())
                .orElseThrow().getStatus()).isEqualTo("PAID");
        verifyNoInteractions(cashfreeClient);
    }

    @Test
    void recoversFailedAndStaleProcessingWebhooksDeduplicatesConcurrentDeliveriesAndAcceptsDelayedRetries() throws Exception {
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            return new GatewayOrderSession(
                    "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_rec_1",
                    "session_rec_1", "ACTIVE", req.amount(), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());

        // Order A: Delayed delivery (45 min old timestamp) + prior FAILED event recovery
        JsonNode p1 = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andReturn());
        long payment1Id = p1.get("id").asLong();
        String gw1 = p1.get("gatewayOrderId").asText();

        String payload1 = webhookJson("PAYMENT_SUCCESS_WEBHOOK", gw1, "cf_pay_rec_1", "SUCCESS", "500.00");
        String eventId1 = cashfreeClient.parseWebhook(payload1, Map.of()).eventId();

        // Simulate a previously FAILED webhook event left behind by a transient error
        PaymentWebhookEvent failedEvent = new PaymentWebhookEvent();
        failedEvent.setGatewayName("CASHFREE");
        failedEvent.setEventId(eventId1);
        failedEvent.setEventType("PAYMENT_SUCCESS_WEBHOOK");
        failedEvent.setGatewayOrderId(gw1);
        failedEvent.setGatewayPaymentId("cf_pay_rec_1");
        failedEvent.setSignatureVerified(true);
        failedEvent.setProcessingStatus("FAILED");
        failedEvent.setErrorMessage("Simulated transient DB failure");
        failedEvent.setPayloadHash(CashfreePaymentGatewayClient.sha256Hex(payload1));
        failedEvent.setProcessedAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        paymentWebhookEventRepository.saveAndFlush(failedEvent);

        // Cashfree retries 45 minutes after event generation -> must verify HMAC, reclaim FAILED, and settle
        String delayedTs = String.valueOf(System.currentTimeMillis() - 2_700_000L);
        String delayedSig = CashfreePaymentGatewayClient.computeHmacSha256Base64(delayedTs + payload1, TEST_SECRET);
        mockMvc.perform(post("/api/payments/webhooks/cashfree")
                        .header("x-webhook-timestamp", delayedTs)
                        .header("x-webhook-signature", delayedSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8.name())
                        .content(payload1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"));

        assertThat(paymentRepository.findById(payment1Id).orElseThrow().getStatus()).isEqualTo("PAID");
        assertThat(orderRepository.findById(testOrder.getId()).orElseThrow().getStatus()).isEqualTo("CONFIRMED");
        assertThat(paymentWebhookEventRepository.findByEventId(eventId1).orElseThrow().getProcessingStatus())
                .isEqualTo("PROCESSED");

        // Order B: Stale PROCESSING crash recovery + Fresh active PROCESSING 409 guard + Concurrent duplicate delivery
        Order orderB = createOrder(customer, listing.getMarket(), listing, 1, new BigDecimal("250.00"), "UPI", "PENDING");
        JsonNode p2 = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + orderB.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andReturn());
        long payment2Id = p2.get("id").asLong();
        String gw2 = p2.get("gatewayOrderId").asText();

        String payload2 = webhookJson("PAYMENT_SUCCESS_WEBHOOK", gw2, "cf_pay_rec_2", "SUCCESS", "250.00");
        String eventId2 = cashfreeClient.parseWebhook(payload2, Map.of()).eventId();

        // First seed a fresh (non-stale) PROCESSING row -> duplicate must get 409 CONFLICT, never 200 DUPLICATE_IGNORED
        PaymentWebhookEvent activeProcessing = new PaymentWebhookEvent();
        activeProcessing.setGatewayName("CASHFREE");
        activeProcessing.setEventId(eventId2);
        activeProcessing.setEventType("PAYMENT_SUCCESS_WEBHOOK");
        activeProcessing.setGatewayOrderId(gw2);
        activeProcessing.setGatewayPaymentId("cf_pay_rec_2");
        activeProcessing.setSignatureVerified(true);
        activeProcessing.setProcessingStatus("PROCESSING");
        activeProcessing.setPayloadHash(CashfreePaymentGatewayClient.sha256Hex(payload2));
        activeProcessing.setProcessedAt(LocalDateTime.now(ZoneOffset.UTC));
        activeProcessing = paymentWebhookEventRepository.saveAndFlush(activeProcessing);

        sendSignedWebhook(payload2).andExpect(status().isConflict());
        assertThat(paymentRepository.findById(payment2Id).orElseThrow().getStatus()).isEqualTo("PENDING");

        // Age the PROCESSING claim past stale threshold (simulating crashed worker) -> concurrent retries must recover ONCE
        activeProcessing.setProcessedAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(10));
        paymentWebhookEventRepository.saveAndFlush(activeProcessing);

        int threads = 6;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                calls.add(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return sendSignedWebhook(payload2).andReturn().getResponse().getStatus();
                });
            }
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> c : calls) {
                futures.add(pool.submit(c));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : futures) {
                statuses.add(f.get(10, TimeUnit.SECONDS));
            }
            assertThat(statuses).allMatch(code -> code == 200 || code == 409);
            assertThat(statuses.stream().filter(code -> code == 200).count()).isGreaterThanOrEqualTo(1L);
        } finally {
            pool.shutdownNow();
        }

        assertThat(paymentRepository.findById(payment2Id).orElseThrow().getStatus()).isEqualTo("PAID");
        assertThat(orderRepository.findById(orderB.getId()).orElseThrow().getStatus()).isEqualTo("CONFIRMED");
        assertThat(paymentAttemptRepository.findByPaymentIdOrderByCreatedAtAsc(payment2Id)).hasSize(1);
        assertThat(paymentWebhookEventRepository.findByEventId(eventId2).orElseThrow().getProcessingStatus())
                .isEqualTo("PROCESSED");
    }

    @Test
    void webhookAmountMismatchPreservesReconciliationFlagAndAuditEventWithoutMarkingOrderPaid() throws Exception {
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            return new GatewayOrderSession(
                    "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_mm_1",
                    "session_mm_1", "ACTIVE", req.amount(), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());

        JsonNode created = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andReturn());
        long paymentId = created.get("id").asLong();
        String gwOrderId = created.get("gatewayOrderId").asText();

        String mismatchPayload = webhookJson("PAYMENT_SUCCESS_WEBHOOK", gwOrderId, "cf_pay_mm_1", "SUCCESS", "1.00");
        String mismatchEventId = cashfreeClient.parseWebhook(mismatchPayload, Map.of()).eventId();

        sendSignedWebhook(mismatchPayload)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("amount mismatch")));

        Order unchangedOrder = orderRepository.findById(testOrder.getId()).orElseThrow();
        assertThat(unchangedOrder.getStatus()).isEqualTo("PENDING");
        assertThat(unchangedOrder.getPaymentStatus()).isEqualTo("PENDING");

        Payment flaggedPayment = paymentRepository.findById(paymentId).orElseThrow();
        assertThat(flaggedPayment.getStatus()).isEqualTo("PENDING");
        assertThat(flaggedPayment.getNeedsReconciliation()).isTrue();
        assertThat(flaggedPayment.getReconciliationReason()).contains("amount mismatch").contains("500.00");

        PaymentWebhookEvent auditEvent = paymentWebhookEventRepository.findByEventId(mismatchEventId).orElseThrow();
        assertThat(auditEvent.getProcessingStatus()).isEqualTo("RECONCILIATION_REQUIRED");
        assertThat(auditEvent.getErrorMessage()).contains("amount mismatch");

        // Repeated mismatch webhook delivery still rejects safely without marking PAID
        sendSignedWebhook(mismatchPayload).andExpect(status().isBadRequest());
        assertThat(orderRepository.findById(testOrder.getId()).orElseThrow().getPaymentStatus()).isEqualTo("PENDING");
    }

    @Test
    void failedInitiationAndPendingVerificationDoNotCorruptOrderOrCreateOrphanPayments() throws Exception {
        // Provider 504 timeout during initiation retains INITIATING_AMBIGUOUS with same gatewayOrderId & hides from customer
        doThrow(new PaymentProcessingException(
                HttpStatus.GATEWAY_TIMEOUT, 504, "gateway_timeout", "api_connection_error",
                "Cashfree payment gateway request timed out"))
                .when(cashfreeClient).createOrder(any());

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isGatewayTimeout());

        List<Payment> afterTimeoutRows = paymentRepository.findByOrderIdOrderByCreatedAtDesc(testOrder.getId());
        assertThat(afterTimeoutRows).hasSize(1);
        Payment retainedAmbiguous = afterTimeoutRows.get(0);
        assertThat(retainedAmbiguous.getStatus()).isEqualTo("INITIATING_AMBIGUOUS");
        String preservedGwOrderId = retainedAmbiguous.getGatewayOrderId();

        // Customer payment history must not expose incomplete INITIATING_AMBIGUOUS reservations
        mockMvc.perform(get("/api/payments/order/" + testOrder.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        Order afterFailInit = orderRepository.findById(testOrder.getId()).orElseThrow();
        assertThat(afterFailInit.getStatus()).isEqualTo("PENDING");
        assertThat(afterFailInit.getPaymentStatus()).isEqualTo("PENDING");

        // Next /initiate probes GET /orders/{preservedGwOrderId} (because Cashfree DID create the order before timeout) and recovers!
        reset(cashfreeClient);
        doReturn(new GatewayOrderStatus(
                preservedGwOrderId, "cf_pend_1", "session_pend_1", "ACTIVE",
                new BigDecimal("500.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25)))
                .when(cashfreeClient).fetchOrder(preservedGwOrderId);

        JsonNode recovered = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andReturn());
        long paymentId = recovered.get("id").asLong();
        String gwOrderId = recovered.get("gatewayOrderId").asText();
        assertThat(gwOrderId).isEqualTo(preservedGwOrderId);
        verify(cashfreeClient, never()).createOrder(any());

        doReturn(List.of(
                new GatewayPaymentAttemptData(
                        gwOrderId, "cf_pay_pending_1", "PENDING", new BigDecimal("500.00"), "INR",
                        "upi", "upi:collect", null, null, null, null, null, "Awaiting UPI approval",
                        LocalDateTime.now(ZoneOffset.UTC), LocalDateTime.now(ZoneOffset.UTC))))
                .when(cashfreeClient).fetchOrderPayments(gwOrderId);

        mockMvc.perform(post("/api/payments/" + paymentId + "/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.verified").value(false))
                .andExpect(jsonPath("$.attempts.length()").value(1));

        Order stillPending = orderRepository.findById(testOrder.getId()).orElseThrow();
        assertThat(stillPending.getStatus()).isEqualTo("PENDING");
        assertThat(stillPending.getPaymentStatus()).isEqualTo("PENDING");
    }

    @Test
    void concurrentDuplicateInitiationRequestsCreateSingleCashfreeSession() throws Exception {
        AtomicInteger createCalls = new AtomicInteger(0);
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            int seq = createCalls.incrementAndGet();
            Thread.sleep(50);
            return new GatewayOrderSession(
                    "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_conc_" + seq,
                    "session_conc_" + seq, "ACTIVE", req.amount(), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());
        doAnswer(inv -> {
            String gwId = inv.getArgument(0);
            return new GatewayOrderStatus(
                    gwId, "cf_conc_1", "session_conc_1", "ACTIVE",
                    new BigDecimal("500.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25));
        }).when(cashfreeClient).fetchOrder(any());

        int threads = 4;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<JsonNode>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                tasks.add(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    MvcResult res = mockMvc.perform(post("/api/payments/initiate")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                            .andExpect(status().isCreated())
                            .andReturn();
                    return readJson(res);
                });
            }
            List<Future<JsonNode>> futures = new ArrayList<>();
            for (Callable<JsonNode> task : tasks) {
                futures.add(pool.submit(task));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<Long> paymentIds = new ArrayList<>();
            for (Future<JsonNode> f : futures) {
                paymentIds.add(f.get(10, TimeUnit.SECONDS).get("id").asLong());
            }
            assertThat(paymentIds).hasSize(threads);
            assertThat(paymentIds.stream().distinct().count()).isEqualTo(1L);
            verify(cashfreeClient, times(1)).createOrder(any());
            assertThat(paymentRepository.findByOrderIdOrderByCreatedAtDesc(testOrder.getId())).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void outOfOrderFailureWebhookCurrencyMismatchAndRbacEnforcementWorkSafely() throws Exception {
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            return new GatewayOrderSession(
                    "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_oo_1",
                    "session_oo_1", "ACTIVE", req.amount(), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());

        JsonNode created = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andReturn());
        long paymentId = created.get("id").asLong();
        String gwOrderId = created.get("gatewayOrderId").asText();

        // Unauthenticated and cross-customer access blocked
        mockMvc.perform(post("/api/payments/" + paymentId + "/verify"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/payments/" + paymentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + intruderToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/payments/" + paymentId + "/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + intruderToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isForbidden());

        // Currency mismatch in webhook rejected with 400 and flagged for reconciliation
        String usdPayload = webhookJson("PAYMENT_SUCCESS_WEBHOOK", gwOrderId, "cf_pay_usd", "SUCCESS", "500.00")
                .replace("\"order_currency\": \"INR\"", "\"order_currency\": \"USD\"")
                .replace("\"payment_currency\": \"INR\"", "\"payment_currency\": \"USD\"");
        sendSignedWebhook(usdPayload)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("currency mismatch")));

        Payment afterUsd = paymentRepository.findById(paymentId).orElseThrow();
        assertThat(afterUsd.getStatus()).isEqualTo("PENDING");
        assertThat(afterUsd.getNeedsReconciliation()).isTrue();
        assertThat(afterUsd.getReconciliationReason()).contains("currency mismatch");
        assertThat(orderRepository.findById(testOrder.getId()).orElseThrow().getPaymentStatus()).isEqualTo("PENDING");

        // Currency mismatch on /verify also rejected with 400
        doReturn(new GatewayOrderStatus(
                gwOrderId, "cf_oo_1", "session_oo_1", "PAID",
                new BigDecimal("500.00"), "USD", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25)))
                .when(cashfreeClient).fetchOrder(gwOrderId);
        doReturn(List.of()).when(cashfreeClient).fetchOrderPayments(gwOrderId);
        mockMvc.perform(post("/api/payments/" + paymentId + "/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isBadRequest());

        // Success webhook marks PAID & CONFIRMED
        String successPayload = webhookJson("PAYMENT_SUCCESS_WEBHOOK", gwOrderId, "cf_pay_oo_win", "SUCCESS", "500.00");
        sendSignedWebhook(successPayload)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"));
        assertThat(paymentRepository.findById(paymentId).orElseThrow().getStatus()).isEqualTo("PAID");
        assertThat(orderRepository.findById(testOrder.getId()).orElseThrow().getStatus()).isEqualTo("CONFIRMED");

        // Delayed out-of-order FAILED & USER_DROPPED webhooks for earlier failed attempts MUST NOT downgrade PAID
        String lateFailPayload = webhookJson("PAYMENT_FAILED_WEBHOOK", gwOrderId, "cf_pay_oo_fail_old", "FAILED", "500.00");
        sendSignedWebhook(lateFailPayload)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"));
        String lateDropPayload = webhookJson("PAYMENT_USER_DROPPED_WEBHOOK", gwOrderId, "cf_pay_oo_drop_old", "USER_DROPPED", "500.00");
        sendSignedWebhook(lateDropPayload)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"));

        Payment finalPayment = paymentRepository.findById(paymentId).orElseThrow();
        Order finalOrder = orderRepository.findById(testOrder.getId()).orElseThrow();
        assertThat(finalPayment.getStatus()).isEqualTo("PAID");
        assertThat(finalPayment.getGatewayPaymentId()).isEqualTo("cf_pay_oo_win");
        assertThat(finalOrder.getStatus()).isEqualTo("CONFIRMED");
        assertThat(finalOrder.getPaymentStatus()).isEqualTo("PAID");
        assertThat(paymentAttemptRepository.findByPaymentIdOrderByCreatedAtAsc(paymentId)).hasSize(3);
    }

    @Test
    void separateServiceInstancesSerializeViaDatabaseReservationAndIsolateOrders() throws Exception {
        Order secondOrder = createOrder(
                customer, listing.getMarket(), listing, 1, new BigDecimal("250.00"), "UPI", "PENDING");

        AtomicInteger createCalls = new AtomicInteger(0);
        Map<String, GatewayOrderSession> sessionsByGatewayOrder = new java.util.concurrent.ConcurrentHashMap<>();
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            int seq = createCalls.incrementAndGet();
            Thread.sleep(150);
            GatewayOrderSession session = new GatewayOrderSession(
                    "CASHFREE",
                    "SANDBOX",
                    req.gatewayOrderId(),
                    "cf_node_" + seq,
                    "session_node_" + seq,
                    "ACTIVE",
                    req.amount(),
                    "INR",
                    LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
            sessionsByGatewayOrder.put(req.gatewayOrderId(), session);
            return session;
        }).when(cashfreeClient).createOrder(any());

        doAnswer(inv -> {
            String gwId = inv.getArgument(0);
            GatewayOrderSession s = sessionsByGatewayOrder.get(gwId);
            return new GatewayOrderStatus(
                    gwId, s.gatewayCfOrderId(), s.paymentSessionId(), "ACTIVE",
                    s.orderAmount(), "INR", s.sessionExpiresAt());
        }).when(cashfreeClient).fetchOrder(any());

        // Construct TWO completely independent PaymentService instances sharing ONLY the database
        PaymentService nodeA = newPaymentServiceInstance(paymentGatewayProperties);
        PaymentService nodeB = newPaymentServiceInstance(paymentGatewayProperties);

        CountDownLatch ready = new CountDownLatch(3);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            Callable<PaymentResponseDTO> nodeATask = () -> {
                authenticateInThread(customer, "CUSTOMER");
                try {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    PaymentRequestDTO req = new PaymentRequestDTO();
                    req.setOrderId(testOrder.getId());
                    req.setPaymentMethod("UPI");
                    return nodeA.initiatePayment(req);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            };
            Callable<PaymentResponseDTO> nodeBTask = () -> {
                authenticateInThread(customer, "CUSTOMER");
                try {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    PaymentRequestDTO req = new PaymentRequestDTO();
                    req.setOrderId(testOrder.getId());
                    req.setPaymentMethod("UPI");
                    return nodeB.initiatePayment(req);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            };
            Callable<PaymentResponseDTO> independentOrderTask = () -> {
                authenticateInThread(customer, "CUSTOMER");
                try {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    PaymentRequestDTO req = new PaymentRequestDTO();
                    req.setOrderId(secondOrder.getId());
                    req.setPaymentMethod("UPI");
                    return nodeB.initiatePayment(req);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            };

            Future<PaymentResponseDTO> futureA = pool.submit(nodeATask);
            Future<PaymentResponseDTO> futureB = pool.submit(nodeBTask);
            Future<PaymentResponseDTO> futureOther = pool.submit(independentOrderTask);

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            PaymentResponseDTO resA = futureA.get(15, TimeUnit.SECONDS);
            PaymentResponseDTO resB = futureB.get(15, TimeUnit.SECONDS);
            PaymentResponseDTO resOther = futureOther.get(15, TimeUnit.SECONDS);

            // Nodes A and B converged on ONE active Cashfree session for testOrder
            assertThat(resA.getId()).isEqualTo(resB.getId());
            assertThat(resA.getGatewayOrderId()).isEqualTo(resB.getGatewayOrderId());
            assertThat(resA.getPaymentSessionId()).isEqualTo(resB.getPaymentSessionId());
            assertThat(resA.getStatus()).isEqualTo("PENDING");
            assertThat(paymentRepository.findByOrderIdOrderByCreatedAtDesc(testOrder.getId())).hasSize(1);

            // Second order initiated independently on Node B
            assertThat(resOther.getOrderId()).isEqualTo(secondOrder.getId());
            assertThat(resOther.getGatewayOrderId()).isNotEqualTo(resA.getGatewayOrderId());
            assertThat(resOther.getStatus()).isEqualTo("PENDING");
            assertThat(paymentRepository.findByOrderIdOrderByCreatedAtDesc(secondOrder.getId())).hasSize(1);

            // Only 2 Cashfree createOrder calls total (1 per order, never 2 for testOrder)
            verify(cashfreeClient, times(2)).createOrder(any());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void expiredAndFailedInitiationReservationsRecoverCleanlyWithoutReturningIncompleteSessions() throws Exception {
        // Seed an abandoned INITIATING reservation (e.g. app crashed/restarted after Cashfree created order)
        Payment staleReservation = new Payment();
        staleReservation.setOrder(testOrder);
        staleReservation.setAmount(testOrder.getTotalAmount());
        staleReservation.setCurrency("INR");
        staleReservation.setEnvironment("SANDBOX");
        staleReservation.setPaymentMethod("UPI");
        staleReservation.setStatus("INITIATING");
        staleReservation.setGatewayName("CASHFREE");
        staleReservation.setGatewayOrderId("cf_ord_stale_crash");
        staleReservation.setSessionExpiresAt(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(5));
        staleReservation = paymentRepository.saveAndFlush(staleReservation);

        // Customer list must hide incomplete INITIATING placeholders, and /verify must reject 409
        mockMvc.perform(get("/api/payments/order/" + testOrder.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(post("/api/payments/" + staleReservation.getId() + "/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isConflict());

        // While reservation lease is STILL VALID, second instance waits (aligned wait timeout) and fails 409 without second POST
        PaymentGatewayProperties shortWaitProps = copyGatewayPropsWithTimeouts(30L, 180L);
        shortWaitProps.getCashfree().setConnectTimeoutMs(1000);
        shortWaitProps.getCashfree().setReadTimeoutMs(1000);
        PaymentService shortWaitService = newPaymentServiceInstance(shortWaitProps);
        authenticateInThread(customer, "CUSTOMER");
        try {
            PaymentRequestDTO req = new PaymentRequestDTO();
            req.setOrderId(testOrder.getId());
            req.setPaymentMethod("UPI");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> shortWaitService.initiatePayment(req))
                    .isInstanceOf(PaymentProcessingException.class)
                    .satisfies(ex -> assertThat(((PaymentProcessingException) ex).getStatus())
                            .isEqualTo(HttpStatus.CONFLICT));
        } finally {
            SecurityContextHolder.clearContext();
        }
        verify(cashfreeClient, never()).createOrder(any());
        verify(cashfreeClient, never()).fetchOrder(any());

        // Once lease expires (restart/crash recovery), node probes GET /orders/{same gatewayOrderId} and recovers ACTIVE session!
        staleReservation.setSessionExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(10));
        paymentRepository.saveAndFlush(staleReservation);

        doReturn(new GatewayOrderStatus(
                "cf_ord_stale_crash", "cf_num_stale", "session_cf_stale", "ACTIVE",
                new BigDecimal("500.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25)))
                .when(cashfreeClient).fetchOrder("cf_ord_stale_crash");

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(staleReservation.getId()))
                .andExpect(jsonPath("$.gatewayOrderId").value("cf_ord_stale_crash"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.paymentSessionId").value("session_cf_stale"));

        verify(cashfreeClient, never()).createOrder(any());
        assertThat(paymentRepository.findByOrderIdOrderByCreatedAtDesc(testOrder.getId())).hasSize(1);
    }

    @Test
    void recoveryHandlesTransient404AndFailsClosedOnRepeated404AndUncertainGetErrors() throws Exception {
        // Scenario 1: Ambiguous 504 -> GET returns 404 once (replication lag), then 200 ACTIVE on delayed re-probe
        doThrow(new PaymentProcessingException(
                HttpStatus.GATEWAY_TIMEOUT, 504, "gateway_timeout", "api_connection_error", "Timeout"))
                .when(cashfreeClient).createOrder(any());

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isGatewayTimeout());

        Payment row1 = paymentRepository.findByOrderIdOrderByCreatedAtDesc(testOrder.getId()).get(0);
        String gw1 = row1.getGatewayOrderId();
        assertThat(row1.getStatus()).isEqualTo("INITIATING_AMBIGUOUS");

        PaymentProcessingException notFoundEx = new PaymentProcessingException(
                HttpStatus.NOT_FOUND, 404, "order_not_found", "invalid_request_error", "HTTP 404 (order_not_found)");
        doThrow(notFoundEx)
                .doReturn(new GatewayOrderStatus(
                        gw1, "cf_reprobe", "session_reprobe", "ACTIVE",
                        new BigDecimal("500.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25)))
                .when(cashfreeClient).fetchOrder(gw1);

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.gatewayOrderId").value(gw1))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.paymentSessionId").value("session_reprobe"));
        verify(cashfreeClient, times(1)).createOrder(any());
        verify(cashfreeClient, times(2)).fetchOrder(gw1);

        // Scenario 2: Order B suffers ambiguous 504 -> GET returns repeated 404 & uncertain errors (401, 429, 500, timeout) -> FAIL CLOSED
        Order order2 = createOrder(customer, listing.getMarket(), listing, 1, new BigDecimal("250.00"), "UPI", "PENDING");
        reset(cashfreeClient);
        doThrow(new PaymentProcessingException(
                HttpStatus.BAD_GATEWAY, null, "api_connection_error", "api_connection_error", "Network reset"))
                .when(cashfreeClient).createOrder(any());

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + order2.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isBadGateway());

        String gw2 = paymentRepository.findByOrderIdOrderByCreatedAtDesc(order2.getId()).get(0).getGatewayOrderId();

        // Repeated 404 across all probes must FAIL CLOSED without creating a second POST /orders
        doThrow(notFoundEx).when(cashfreeClient).fetchOrder(gw2);
        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + order2.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isServiceUnavailable());
        verify(cashfreeClient, times(1)).createOrder(any());
        Payment stillAmbiguous = paymentRepository.findByOrderIdOrderByCreatedAtDesc(order2.getId()).get(0);
        assertThat(stillAmbiguous.getStatus()).isEqualTo("INITIATING_AMBIGUOUS");
        assertThat(stillAmbiguous.getGatewayOrderId()).isEqualTo(gw2);

        // Uncertain GET errors (401, 429, 500, 504 timeout) must ALL fail closed retaining same gatewayOrderId
        List<PaymentProcessingException> uncertainErrors = List.of(
                new PaymentProcessingException(HttpStatus.BAD_GATEWAY, 401, "authentication_error", "authentication_error", "401"),
                new PaymentProcessingException(HttpStatus.BAD_GATEWAY, 429, "rate_limit_error", "rate_limit_error", "429"),
                new PaymentProcessingException(HttpStatus.BAD_GATEWAY, 500, "api_error", "api_error", "500"),
                new PaymentProcessingException(HttpStatus.GATEWAY_TIMEOUT, 504, "gateway_timeout", "api_connection_error", "504"));
        for (PaymentProcessingException getErr : uncertainErrors) {
            doThrow(getErr).when(cashfreeClient).fetchOrder(gw2);
            int expectedHttp = getErr.getStatus().value();
            mockMvc.perform(post("/api/payments/initiate")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"orderId\":" + order2.getId() + ",\"paymentMethod\":\"UPI\"}"))
                    .andExpect(status().is(expectedHttp));
        }
        verify(cashfreeClient, times(1)).createOrder(any());
        assertThat(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order2.getId())).hasSize(1);
        assertThat(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order2.getId()).get(0).getGatewayOrderId())
                .isEqualTo(gw2);
    }

    @Test
    void recoveryHandlesPaidAndExpiredRemoteStatesWithoutCreatingDuplicateOrders() throws Exception {
        // Paid order discovered during recovery of expired INITIATING reservation
        Payment paidStale = new Payment();
        paidStale.setOrder(testOrder);
        paidStale.setAmount(testOrder.getTotalAmount());
        paidStale.setCurrency("INR");
        paidStale.setEnvironment("SANDBOX");
        paidStale.setPaymentMethod("UPI");
        paidStale.setStatus("INITIATING");
        paidStale.setGatewayName("CASHFREE");
        paidStale.setGatewayOrderId("cf_ord_rec_paid");
        paidStale.setSessionExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        paymentRepository.saveAndFlush(paidStale);

        doReturn(new GatewayOrderStatus(
                "cf_ord_rec_paid", "cf_num_paid", "session_rec_paid", "PAID",
                new BigDecimal("500.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(20)))
                .when(cashfreeClient).fetchOrder("cf_ord_rec_paid");
        doReturn(List.of(
                new GatewayPaymentAttemptData(
                        "cf_ord_rec_paid", "cf_pay_rec_paid", "SUCCESS", new BigDecimal("500.00"), "INR",
                        "upi", "upi:intent", "UTRRECPAID", null, null, null, null, "Success",
                        LocalDateTime.now(ZoneOffset.UTC), LocalDateTime.now(ZoneOffset.UTC))))
                .when(cashfreeClient).fetchOrderPayments("cf_ord_rec_paid");

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isConflict());

        assertThat(orderRepository.findById(testOrder.getId()).orElseThrow().getStatus()).isEqualTo("CONFIRMED");
        assertThat(orderRepository.findById(testOrder.getId()).orElseThrow().getPaymentStatus()).isEqualTo("PAID");
        verify(cashfreeClient, never()).createOrder(any());

        // EXPIRED order discovered during recovery marks EXPIRED explicitly without silently issuing new POST
        Order orderExp = createOrder(customer, listing.getMarket(), listing, 1, new BigDecimal("250.00"), "UPI", "PENDING");
        Payment expStale = new Payment();
        expStale.setOrder(orderExp);
        expStale.setAmount(orderExp.getTotalAmount());
        expStale.setCurrency("INR");
        expStale.setEnvironment("SANDBOX");
        expStale.setPaymentMethod("UPI");
        expStale.setStatus("INITIATING");
        expStale.setGatewayName("CASHFREE");
        expStale.setGatewayOrderId("cf_ord_rec_exp");
        expStale.setSessionExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        expStale = paymentRepository.saveAndFlush(expStale);

        doReturn(new GatewayOrderStatus(
                "cf_ord_rec_exp", "cf_num_exp", "session_rec_exp", "EXPIRED",
                new BigDecimal("250.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).minusMinutes(5)))
                .when(cashfreeClient).fetchOrder("cf_ord_rec_exp");

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + orderExp.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isConflict());
        verify(cashfreeClient, never()).createOrder(any());
        assertThat(paymentRepository.findById(expStale.getId()).orElseThrow().getStatus()).isEqualTo("EXPIRED");
    }

    @Test
    void safeRateLimitRetryPreservesFrozenExpiryAndRecoversFrom409OrderAlreadyExists() throws Exception {
        java.util.List<GatewayCreateOrderRequest> capturedRequests = new java.util.concurrent.CopyOnWriteArrayList<>();
        PaymentProcessingException rateLimitEx = new PaymentProcessingException(
                HttpStatus.BAD_GATEWAY, 429, "rate_limit_error", "rate_limit_error", "HTTP 429");
        PaymentProcessingException notFoundEx = new PaymentProcessingException(
                HttpStatus.NOT_FOUND, 404, "order_not_found", "invalid_request_error", "HTTP 404");
        PaymentProcessingException duplicateConflictEx = new PaymentProcessingException(
                HttpStatus.CONFLICT, 409, "order_already_exists", "invalid_request_error", "order_already_exists");

        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            capturedRequests.add(req);
            if (capturedRequests.size() == 1) {
                throw rateLimitEx;
            }
            throw duplicateConflictEx;
        }).when(cashfreeClient).createOrder(any());

        // Attempt 1 hits 429 throttle -> reservation becomes INITIATING_RETRYABLE preserving gatewayOrderId & frozen createdAt
        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isBadGateway());

        Payment retryableRow = paymentRepository.findByOrderIdOrderByCreatedAtDesc(testOrder.getId()).get(0);
        assertThat(retryableRow.getStatus()).isEqualTo("INITIATING_RETRYABLE");
        String originalGwOrderId = retryableRow.getGatewayOrderId();

        // Retry probes GET (gets 404 across probes) -> retries POST with IDENTICAL gatewayOrderId & frozen expiryTime -> gets 409 -> recovers via GET
        java.util.concurrent.atomic.AtomicInteger fetchCount = new java.util.concurrent.atomic.AtomicInteger(0);
        int probesUntilPost = 1 + paymentGatewayProperties.getRecoveryReprobeCount();
        doAnswer(inv -> {
            if (fetchCount.incrementAndGet() <= probesUntilPost) {
                throw notFoundEx;
            }
            return new GatewayOrderStatus(
                    originalGwOrderId, "cf_num_409", "session_409_ok", "ACTIVE",
                    new BigDecimal("500.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25));
        }).when(cashfreeClient).fetchOrder(originalGwOrderId);

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.gatewayOrderId").value(originalGwOrderId))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.paymentSessionId").value("session_409_ok"));

        assertThat(capturedRequests).hasSize(2);
        assertThat(capturedRequests.get(1).gatewayOrderId()).isEqualTo(capturedRequests.get(0).gatewayOrderId());
        assertThat(capturedRequests.get(1).expiryTime()).isEqualTo(capturedRequests.get(0).expiryTime());
    }

    @Test
    void leaseAndWaitTimeoutsAlignWithConfiguredHttpTimeouts() {
        PaymentGatewayProperties misconfigured = copyGatewayPropsWithTimeouts(5L, 100L);
        misconfigured.getCashfree().setConnectTimeoutMs(5000);
        misconfigured.getCashfree().setReadTimeoutMs(10000);

        long effectiveLease = misconfigured.resolveEffectiveInitiationLeaseSeconds();
        long effectiveWaitMs = misconfigured.resolveEffectiveInitiationWaitTimeoutMs();

        assertThat(effectiveLease).isGreaterThanOrEqualTo(20L); // > 5s + 10s + 5s margin
        assertThat(effectiveWaitMs).isGreaterThan(15000L);
        assertThat(effectiveWaitMs).isLessThan(effectiveLease * 1000L);
    }

    @Test
    void adminServiceVerificationAttributesAdminActorWhileHttpAdminRemainsForbidden() throws Exception {
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            return new GatewayOrderSession(
                    "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_actor_1",
                    "session_actor_1", "ACTIVE", req.amount(), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());

        JsonNode created = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andReturn());
        long paymentId = created.get("id").asLong();
        String gwOrderId = created.get("gatewayOrderId").asText();

        // HTTP endpoint remains strictly ROLE_CUSTOMER
        mockMvc.perform(post("/api/payments/" + paymentId + "/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isForbidden());

        // Service-level verification by an Admin attributes OrderStatusHistory.changedBy to Admin
        doReturn(new GatewayOrderStatus(
                gwOrderId, "cf_actor_1", "session_actor_1", "PAID",
                new BigDecimal("500.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25)))
                .when(cashfreeClient).fetchOrder(gwOrderId);
        doReturn(List.of(
                new GatewayPaymentAttemptData(
                        gwOrderId, "cf_pay_actor_1", "SUCCESS", new BigDecimal("500.00"), "INR",
                        "upi", "upi:intent", "UTRACTOR1", null, null, null, null, "Success",
                        LocalDateTime.now(ZoneOffset.UTC), LocalDateTime.now(ZoneOffset.UTC))))
                .when(cashfreeClient).fetchOrderPayments(gwOrderId);

        authenticateInThread(admin, "ADMIN");
        try {
            PaymentResponseDTO verified = paymentService.verifyPaymentById(paymentId);
            assertThat(verified.getStatus()).isEqualTo("PAID");
        } finally {
            SecurityContextHolder.clearContext();
        }

        List<OrderStatusHistory> history = orderStatusHistoryRepository.findByOrderIdOrderByChangedAtAsc(testOrder.getId());
        OrderStatusHistory confirmedEntry = history.stream()
                .filter(h -> "CONFIRMED".equals(h.getNewStatus()))
                .findFirst()
                .orElseThrow();
        assertThat(confirmedEntry.getChangedBy().getId()).isEqualTo(admin.getId());
    }

    @Test
    void sameSecondPaymentRecordsUseIdDescTieBreakerAndCodSettlementTargetsLatestRow() throws Exception {
        LocalDateTime sameSecond = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);

        Payment olderFailedOnline = new Payment();
        olderFailedOnline.setOrder(testOrder);
        olderFailedOnline.setAmount(testOrder.getTotalAmount());
        olderFailedOnline.setCurrency("INR");
        olderFailedOnline.setEnvironment("SANDBOX");
        olderFailedOnline.setPaymentMethod("UPI");
        olderFailedOnline.setStatus("FAILED");
        olderFailedOnline.setGatewayName("CASHFREE");
        olderFailedOnline.setGatewayOrderId("cf_ord_same_sec_old");
        olderFailedOnline.setCreatedAt(sameSecond);
        olderFailedOnline = paymentRepository.saveAndFlush(olderFailedOnline);

        Payment newerCod = new Payment();
        newerCod.setOrder(testOrder);
        newerCod.setAmount(testOrder.getTotalAmount());
        newerCod.setCurrency("INR");
        newerCod.setEnvironment("OFFLINE");
        newerCod.setPaymentMethod("COD");
        newerCod.setStatus("COD_PENDING");
        newerCod.setGatewayName("OFFLINE_COD");
        newerCod.setCreatedAt(sameSecond);
        newerCod = paymentRepository.saveAndFlush(newerCod);

        assertThat(newerCod.getId()).isGreaterThan(olderFailedOnline.getId());
        assertThat(olderFailedOnline.getCreatedAt()).isEqualTo(newerCod.getCreatedAt());

        List<Payment> byOrder = paymentRepository.findByOrderIdOrderByCreatedAtDesc(testOrder.getId());
        assertThat(byOrder).extracting(Payment::getId)
                .containsExactly(newerCod.getId(), olderFailedOnline.getId());

        Payment top = paymentRepository.findTopByOrderIdOrderByCreatedAtDesc(testOrder.getId()).orElseThrow();
        assertThat(top.getId()).isEqualTo(newerCod.getId());

        List<Payment> adminAll = paymentRepository.findAllWithOrderOrderByCreatedAtDesc();
        assertThat(adminAll).extracting(Payment::getId)
                .containsExactly(newerCod.getId(), olderFailedOnline.getId());

        // Switching/re-initiating COD + settling on delivery must target the newer COD row, not older FAILED row
        testOrder.setPaymentMethod("COD");
        testOrder.setPaymentStatus("COD_PENDING");
        orderRepository.saveAndFlush(testOrder);

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"COD\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(newerCod.getId()))
                .andExpect(jsonPath("$.status").value("COD_PENDING"));

        mockMvc.perform(patch("/api/admin/orders/" + testOrder.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PACKED\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/admin/orders/" + testOrder.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DELIVERED\"}"))
                .andExpect(status().isOk());

        assertThat(paymentRepository.findById(newerCod.getId()).orElseThrow().getStatus()).isEqualTo("PAID");
        assertThat(paymentRepository.findById(olderFailedOnline.getId()).orElseThrow().getStatus()).isEqualTo("FAILED");
    }

    @Test
    void expiredRetryableReservationRecoversAfterRepeated404WithoutTrappingOrderOrCreatingDuplicate() throws Exception {
        PaymentProcessingException rateLimitEx = new PaymentProcessingException(
                HttpStatus.BAD_GATEWAY, 429, "rate_limit_error", "rate_limit_error", "HTTP 429");
        PaymentProcessingException notFoundEx = new PaymentProcessingException(
                HttpStatus.NOT_FOUND, 404, "order_not_found", "invalid_request_error", "HTTP 404");

        // Case 1: Nearing frozen expiry boundary (<= 1 min left) with repeated GET 404 stays INITIATING_RETRYABLE (503)
        Order boundaryOrder = createOrder(customer, listing.getMarket(), listing, 1, new BigDecimal("250.00"), "UPI", "PENDING");
        int expiryMin = Math.max(5, paymentGatewayProperties.getCashfree().getSessionExpiryMinutes());
        Payment boundaryRow = new Payment();
        boundaryRow.setOrder(boundaryOrder);
        boundaryRow.setAmount(boundaryOrder.getTotalAmount());
        boundaryRow.setCurrency("INR");
        boundaryRow.setEnvironment("SANDBOX");
        boundaryRow.setPaymentMethod("UPI");
        boundaryRow.setStatus("INITIATING_RETRYABLE");
        boundaryRow.setGatewayName("CASHFREE");
        boundaryRow.setGatewayOrderId("cf_ord_retry_boundary");
        boundaryRow.setSessionExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(5));
        boundaryRow.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(expiryMin).plusSeconds(25));
        boundaryRow = paymentRepository.saveAndFlush(boundaryRow);

        doThrow(notFoundEx).when(cashfreeClient).fetchOrder("cf_ord_retry_boundary");
        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + boundaryOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isServiceUnavailable());
        verify(cashfreeClient, never()).createOrder(any());
        Payment afterBoundary = paymentRepository.findById(boundaryRow.getId()).orElseThrow();
        assertThat(afterBoundary.getStatus()).isEqualTo("INITIATING_RETRYABLE");

        // Case 2: Attempt 1 gets 429 -> transient GET 502 error fails closed keeping INITIATING_RETRYABLE ->
        // after frozen order_expiry_time passes and GET returns 404, old attempt is preserved as EXPIRED and new attempt succeeds!
        reset(cashfreeClient);
        AtomicInteger createCalls = new AtomicInteger(0);
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            if (createCalls.incrementAndGet() == 1) {
                throw rateLimitEx;
            }
            return new GatewayOrderSession(
                    "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_new_after_exp",
                    "session_new_after_exp", "ACTIVE", req.amount(), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isBadGateway());

        Payment oldRetryable = paymentRepository.findByOrderIdOrderByCreatedAtDesc(testOrder.getId()).get(0);
        String oldGwOrderId = oldRetryable.getGatewayOrderId();
        assertThat(oldRetryable.getStatus()).isEqualTo("INITIATING_RETRYABLE");

        // Move createdAt past frozen order_expiry_time (35 minutes ago)
        LocalDateTime pastCreatedAt = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(expiryMin + 5).truncatedTo(ChronoUnit.SECONDS);
        Long oldPaymentId = oldRetryable.getId();
        transactionTemplate.executeWithoutResult(status -> entityManager
                .createQuery("UPDATE Payment p SET p.createdAt = :ts WHERE p.id = :id")
                .setParameter("ts", pastCreatedAt)
                .setParameter("id", oldPaymentId)
                .executeUpdate());

        // Transient GET failure while expired must fail closed WITHOUT converting INITIATING_RETRYABLE to INITIATING_AMBIGUOUS
        doThrow(new PaymentProcessingException(HttpStatus.BAD_GATEWAY, 502, "api_error", "api_error", "Transient 502"))
                .when(cashfreeClient).fetchOrder(oldGwOrderId);
        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isBadGateway());
        assertThat(paymentRepository.findById(oldPaymentId).orElseThrow().getStatus()).isEqualTo("INITIATING_RETRYABLE");
        verify(cashfreeClient, times(1)).createOrder(any());

        // Once GET returns repeated 404 after frozen expiry has elapsed, preserve old attempt as EXPIRED and issue new session
        doThrow(notFoundEx).when(cashfreeClient).fetchOrder(oldGwOrderId);
        JsonNode recoveredNew = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andReturn());

        String newGwOrderId = recoveredNew.get("gatewayOrderId").asText();
        assertThat(newGwOrderId).isNotEqualTo(oldGwOrderId);
        assertThat(recoveredNew.get("paymentSessionId").asText()).isEqualTo("session_new_after_exp");
        verify(cashfreeClient, times(2)).createOrder(any());

        List<Payment> allRows = paymentRepository.findByOrderIdOrderByCreatedAtDesc(testOrder.getId());
        assertThat(allRows).hasSize(2);
        Payment preservedOld = paymentRepository.findById(oldPaymentId).orElseThrow();
        assertThat(preservedOld.getStatus()).isEqualTo("EXPIRED");
        assertThat(preservedOld.getGatewayOrderId()).isEqualTo(oldGwOrderId);
    }

    @Test
    void changedReturnUrlOnRetryAndDelayedVisibilityAfter429PreserveSingleRemoteOrder() throws Exception {
        PaymentProcessingException rateLimitEx = new PaymentProcessingException(
                HttpStatus.BAD_GATEWAY, 429, "rate_limit_error", "rate_limit_error", "HTTP 429");
        PaymentProcessingException notFoundEx = new PaymentProcessingException(
                HttpStatus.NOT_FOUND, 404, "order_not_found", "invalid_request_error", "HTTP 404");

        // Part A: Changing returnUrl on retry still emits identical Cashfree create-order payload
        String priorDefaultReturnUrl = paymentGatewayProperties.getCashfree().getDefaultReturnUrl();
        paymentGatewayProperties.getCashfree().setDefaultReturnUrl("https://shop.fresh.in/payment-status");
        try {
            List<GatewayCreateOrderRequest> captured = new java.util.concurrent.CopyOnWriteArrayList<>();
            doAnswer(inv -> {
                GatewayCreateOrderRequest req = inv.getArgument(0);
                captured.add(req);
                if (captured.size() == 1) {
                    throw rateLimitEx;
                }
                return new GatewayOrderSession(
                        "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_ret_ok",
                        "session_ret_ok", "ACTIVE", req.amount(), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
            }).when(cashfreeClient).createOrder(any());

            mockMvc.perform(post("/api/payments/initiate")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"orderId\":" + testOrder.getId()
                                    + ",\"paymentMethod\":\"UPI\",\"returnUrl\":\"https://client.example/return-1\"}"))
                    .andExpect(status().isBadGateway());

            String gwIdA = paymentRepository.findByOrderIdOrderByCreatedAtDesc(testOrder.getId()).get(0).getGatewayOrderId();
            doThrow(notFoundEx).when(cashfreeClient).fetchOrder(gwIdA);

            mockMvc.perform(post("/api/payments/initiate")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"orderId\":" + testOrder.getId()
                                    + ",\"paymentMethod\":\"UPI\",\"returnUrl\":\"https://client.example/return-2\"}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.gatewayOrderId").value(gwIdA))
                    .andExpect(jsonPath("$.paymentSessionId").value("session_ret_ok"));

            assertThat(captured).hasSize(2);
            assertThat(captured.get(0)).isEqualTo(captured.get(1));
            assertThat(captured.get(0).returnUrl()).isEqualTo("https://shop.fresh.in/payment-status");
        } finally {
            paymentGatewayProperties.getCashfree().setDefaultReturnUrl(priorDefaultReturnUrl);
        }

        // Part B: 429 followed by delayed provider visibility (GET 404 then 200 ACTIVE on reprobe) recovers without second POST
        Order delayedOrder = createOrder(customer, listing.getMarket(), listing, 1, new BigDecimal("250.00"), "UPI", "PENDING");
        reset(cashfreeClient);
        doThrow(rateLimitEx).when(cashfreeClient).createOrder(any());

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + delayedOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isBadGateway());

        String delayedGwId = paymentRepository.findByOrderIdOrderByCreatedAtDesc(delayedOrder.getId()).get(0).getGatewayOrderId();
        doThrow(notFoundEx)
                .doReturn(new GatewayOrderStatus(
                        delayedGwId, "cf_429_delayed", "session_429_delayed", "ACTIVE",
                        new BigDecimal("250.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25)))
                .when(cashfreeClient).fetchOrder(delayedGwId);

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + delayedOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.gatewayOrderId").value(delayedGwId))
                .andExpect(jsonPath("$.paymentSessionId").value("session_429_delayed"));

        verify(cashfreeClient, times(1)).createOrder(any());
        verify(cashfreeClient, times(2)).fetchOrder(delayedGwId);
    }

    @Test
    void paidRecoveryHandlesFetchOrderPaymentsFailureWithoutActiveLeaseOrStaleOverwrite() throws Exception {
        // Part A: fetchOrderPayments throws during PAID recovery -> expires lease, marks needsReconciliation, next retry succeeds cleanly
        Payment staleA = new Payment();
        staleA.setOrder(testOrder);
        staleA.setAmount(testOrder.getTotalAmount());
        staleA.setCurrency("INR");
        staleA.setEnvironment("SANDBOX");
        staleA.setPaymentMethod("UPI");
        staleA.setStatus("INITIATING");
        staleA.setGatewayName("CASHFREE");
        staleA.setGatewayOrderId("cf_ord_paid_fail_att");
        staleA.setSessionExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(2));
        staleA = paymentRepository.saveAndFlush(staleA);

        doReturn(new GatewayOrderStatus(
                "cf_ord_paid_fail_att", "cf_num_pfa", "session_pfa", "PAID",
                new BigDecimal("500.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25)))
                .when(cashfreeClient).fetchOrder("cf_ord_paid_fail_att");
        doThrow(new PaymentProcessingException(
                HttpStatus.GATEWAY_TIMEOUT, 504, "gateway_timeout", "api_connection_error", "Timeout fetching payments"))
                .when(cashfreeClient).fetchOrderPayments("cf_ord_paid_fail_att");

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isGatewayTimeout());

        Payment afterFailure = paymentRepository.findById(staleA.getId()).orElseThrow();
        assertThat(afterFailure.getStatus()).isEqualTo("INITIATING_AMBIGUOUS");
        assertThat(afterFailure.getNeedsReconciliation()).isTrue();
        assertThat(afterFailure.getReconciliationReason()).contains("attempt lookup failed");
        assertThat(afterFailure.getSessionExpiresAt()).isBefore(LocalDateTime.now(ZoneOffset.UTC).plusSeconds(1));

        // Immediate retry without waiting 30s succeeds in reconciling PAID
        doReturn(List.of(new GatewayPaymentAttemptData(
                "cf_ord_paid_fail_att", "cf_pay_pfa_ok", "SUCCESS", new BigDecimal("500.00"), "INR",
                "upi", "upi:intent", "UTRPFA1", null, null, null, null, "Success",
                LocalDateTime.now(ZoneOffset.UTC), LocalDateTime.now(ZoneOffset.UTC))))
                .when(cashfreeClient).fetchOrderPayments("cf_ord_paid_fail_att");

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isConflict());
        assertThat(paymentRepository.findById(staleA.getId()).orElseThrow().getStatus()).isEqualTo("PAID");
        assertThat(orderRepository.findById(testOrder.getId()).orElseThrow().getPaymentStatus()).isEqualTo("PAID");

        // Part B: Stale worker failing fetchOrderPayments AFTER another worker/webhook already finalized PAID must NOT overwrite PAID
        Order racedOrder = createOrder(customer, listing.getMarket(), listing, 1, new BigDecimal("250.00"), "UPI", "PENDING");
        Payment racedRow = new Payment();
        racedRow.setOrder(racedOrder);
        racedRow.setAmount(racedOrder.getTotalAmount());
        racedRow.setCurrency("INR");
        racedRow.setEnvironment("SANDBOX");
        racedRow.setPaymentMethod("UPI");
        racedRow.setStatus("INITIATING");
        racedRow.setGatewayName("CASHFREE");
        racedRow.setGatewayOrderId("cf_ord_paid_race");
        racedRow.setSessionExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(2));
        racedRow = paymentRepository.saveAndFlush(racedRow);
        Long racedPaymentId = racedRow.getId();

        doReturn(new GatewayOrderStatus(
                "cf_ord_paid_race", "cf_num_race", "session_race", "PAID",
                new BigDecimal("250.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(25)))
                .when(cashfreeClient).fetchOrder("cf_ord_paid_race");
        doAnswer(inv -> {
            transactionTemplate.executeWithoutResult(status -> {
                Payment concurrent = paymentRepository.findById(racedPaymentId).orElseThrow();
                concurrent.setStatus("PAID");
                concurrent.setGatewayPaymentId("cf_pay_winner");
                concurrent.setSessionExpiresAt(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(20));
                paymentRepository.saveAndFlush(concurrent);
            });
            throw new PaymentProcessingException(HttpStatus.BAD_GATEWAY, 502, "api_error", "api_error", "502");
        }).when(cashfreeClient).fetchOrderPayments("cf_ord_paid_race");

        mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + racedOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isBadGateway());

        Payment preservedPaid = paymentRepository.findById(racedPaymentId).orElseThrow();
        assertThat(preservedPaid.getStatus()).isEqualTo("PAID");
        assertThat(preservedPaid.getGatewayPaymentId()).isEqualTo("cf_pay_winner");
        assertThat(preservedPaid.getNeedsReconciliation()).isFalse();
    }

    @Test
    void missingOrIncompleteFinancialMetadataDuringRecoveryFailsClosed() throws Exception {
        List<GatewayOrderStatus> incompleteResponses = List.of(
                new GatewayOrderStatus("cf_ord_meta", "cf_1", "sess_1", "ACTIVE", null, "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(20)),
                new GatewayOrderStatus("cf_ord_meta", "cf_1", "sess_1", "ACTIVE", new BigDecimal("500.00"), null, LocalDateTime.now(ZoneOffset.UTC).plusMinutes(20)),
                new GatewayOrderStatus(null, "cf_1", "sess_1", "ACTIVE", new BigDecimal("500.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(20)),
                new GatewayOrderStatus("cf_ord_meta", "cf_1", "sess_1", "ACTIVE", new BigDecimal("1.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(20)),
                new GatewayOrderStatus("cf_ord_meta", "cf_1", "sess_1", "ACTIVE", new BigDecimal("500.00"), "USD", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(20)),
                new GatewayOrderStatus("cf_ord_meta", "cf_1", "sess_1", "PAID", null, "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(20)),
                new GatewayOrderStatus("cf_ord_meta", "cf_1", "sess_1", "PAID", new BigDecimal("500.00"), "  ", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(20)),
                new GatewayOrderStatus("cf_ord_meta", "cf_1", "sess_1", "PAID", new BigDecimal("99.00"), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(20))
        );

        for (int i = 0; i < incompleteResponses.size(); i++) {
            Order ord = createOrder(customer, listing.getMarket(), listing, 1, new BigDecimal("500.00"), "UPI", "PENDING");
            String gwId = "cf_ord_meta";
            GatewayOrderStatus badRemote = incompleteResponses.get(i);
            // Distinct gatewayOrderId per order so unique constraint holds
            String uniqueGwId = gwId + "_" + i;
            GatewayOrderStatus adjustedRemote = new GatewayOrderStatus(
                    badRemote.gatewayOrderId() != null ? uniqueGwId : null,
                    badRemote.gatewayCfOrderId(),
                    badRemote.paymentSessionId(),
                    badRemote.orderStatus(),
                    badRemote.orderAmount(),
                    badRemote.orderCurrency(),
                    badRemote.sessionExpiresAt());

            Payment res = new Payment();
            res.setOrder(ord);
            res.setAmount(ord.getTotalAmount());
            res.setCurrency("INR");
            res.setEnvironment("SANDBOX");
            res.setPaymentMethod("UPI");
            res.setStatus("INITIATING_AMBIGUOUS");
            res.setGatewayName("CASHFREE");
            res.setGatewayOrderId(uniqueGwId);
            res.setSessionExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(2));
            res = paymentRepository.saveAndFlush(res);

            doReturn(adjustedRemote).when(cashfreeClient).fetchOrder(uniqueGwId);
            doReturn(List.of()).when(cashfreeClient).fetchOrderPayments(uniqueGwId);

            mockMvc.perform(post("/api/payments/initiate")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"orderId\":" + ord.getId() + ",\"paymentMethod\":\"UPI\"}"))
                    .andExpect(status().isBadGateway());

            Payment afterReject = paymentRepository.findById(res.getId()).orElseThrow();
            assertThat(afterReject.getStatus()).isEqualTo("INITIATING_AMBIGUOUS");
            assertThat(afterReject.getNeedsReconciliation()).isTrue();
            assertThat(afterReject.getSessionExpiresAt()).isBefore(LocalDateTime.now(ZoneOffset.UTC).plusSeconds(1));

            Order unchangedOrder = orderRepository.findById(ord.getId()).orElseThrow();
            assertThat(unchangedOrder.getStatus()).isEqualTo("PENDING");
            assertThat(unchangedOrder.getPaymentStatus()).isEqualTo("PENDING");
        }
        verify(cashfreeClient, never()).createOrder(any());
    }

    @Test
    void differentJvmTimezonesComputeIdenticalFrozenOrderExpiryAndUtcLeases() throws Exception {
        PaymentProcessingException rateLimitEx = new PaymentProcessingException(
                HttpStatus.BAD_GATEWAY, 429, "rate_limit_error", "rate_limit_error", "HTTP 429");
        PaymentProcessingException notFoundEx = new PaymentProcessingException(
                HttpStatus.NOT_FOUND, 404, "order_not_found", "invalid_request_error", "HTTP 404");

        List<GatewayCreateOrderRequest> captured = new java.util.concurrent.CopyOnWriteArrayList<>();
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            captured.add(req);
            if (captured.size() == 1) {
                throw rateLimitEx;
            }
            return new GatewayOrderSession(
                    "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_tz_ok",
                    "session_tz_ok", "ACTIVE", req.amount(), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());

        PaymentService nodeKolkata = newPaymentServiceInstance(paymentGatewayProperties);
        PaymentService nodeNewYork = newPaymentServiceInstance(paymentGatewayProperties);
        TimeZone originalTz = TimeZone.getDefault();
        try {
            // Instance A in Asia/Kolkata claims reservation & hits 429
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));
            authenticateInThread(customer, "CUSTOMER");
            try {
                PaymentRequestDTO req1 = new PaymentRequestDTO();
                req1.setOrderId(testOrder.getId());
                req1.setPaymentMethod("UPI");
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> nodeKolkata.initiatePayment(req1))
                        .isInstanceOf(PaymentProcessingException.class);
            } finally {
                SecurityContextHolder.clearContext();
            }

            Payment row = paymentRepository.findByOrderIdOrderByCreatedAtDesc(testOrder.getId()).get(0);
            String gwId = row.getGatewayOrderId();
            LocalDateTime utcNow = LocalDateTime.now(ZoneOffset.UTC);
            assertThat(row.getCreatedAt()).isBetween(utcNow.minusMinutes(1), utcNow.plusMinutes(1));
            assertThat(row.getSessionExpiresAt()).isBefore(utcNow.plusSeconds(2));

            // Instance B in America/New_York recovers and must emit identical UTC frozen order_expiry_time
            doThrow(notFoundEx).when(cashfreeClient).fetchOrder(gwId);
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            authenticateInThread(customer, "CUSTOMER");
            try {
                PaymentRequestDTO req2 = new PaymentRequestDTO();
                req2.setOrderId(testOrder.getId());
                req2.setPaymentMethod("UPI");
                PaymentResponseDTO recovered = nodeNewYork.initiatePayment(req2);
                assertThat(recovered.getGatewayOrderId()).isEqualTo(gwId);
                assertThat(recovered.getStatus()).isEqualTo("PENDING");
            } finally {
                SecurityContextHolder.clearContext();
            }

            assertThat(captured).hasSize(2);
            assertThat(captured.get(0).expiryTime().getOffset()).isEqualTo(ZoneOffset.UTC);
            assertThat(captured.get(1).expiryTime()).isEqualTo(captured.get(0).expiryTime());

            // Also verify active UTC lease created in Asia/Kolkata is respected as still-valid in America/New_York
            Order leaseOrder = createOrder(customer, listing.getMarket(), listing, 1, new BigDecimal("250.00"), "UPI", "PENDING");
            Payment activeLease = new Payment();
            activeLease.setOrder(leaseOrder);
            activeLease.setAmount(leaseOrder.getTotalAmount());
            activeLease.setCurrency("INR");
            activeLease.setEnvironment("SANDBOX");
            activeLease.setPaymentMethod("UPI");
            activeLease.setStatus("INITIATING");
            activeLease.setGatewayName("CASHFREE");
            activeLease.setGatewayOrderId("cf_ord_tz_lease");
            activeLease.setSessionExpiresAt(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(2));
            paymentRepository.saveAndFlush(activeLease);

            PaymentGatewayProperties shortWaitProps = copyGatewayPropsWithTimeouts(30L, 120L);
            shortWaitProps.getCashfree().setConnectTimeoutMs(1000);
            shortWaitProps.getCashfree().setReadTimeoutMs(1000);
            PaymentService shortWaitNewYork = newPaymentServiceInstance(shortWaitProps);

            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            authenticateInThread(customer, "CUSTOMER");
            try {
                PaymentRequestDTO leaseReq = new PaymentRequestDTO();
                leaseReq.setOrderId(leaseOrder.getId());
                leaseReq.setPaymentMethod("UPI");
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> shortWaitNewYork.initiatePayment(leaseReq))
                        .isInstanceOf(PaymentProcessingException.class)
                        .satisfies(ex -> assertThat(((PaymentProcessingException) ex).getStatus())
                                .isEqualTo(HttpStatus.CONFLICT));
            } finally {
                SecurityContextHolder.clearContext();
            }
        } finally {
            TimeZone.setDefault(originalTz);
        }
    }

    @Test
    void staleWebhookWorkerIsFencedWithoutReapplyingOutcomeAfterClaimReclaimed() throws Exception {
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            return new GatewayOrderSession(
                    "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_wh_fence_1",
                    "session_wh_fence_1", "ACTIVE", req.amount(), "INR", LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());

        JsonNode p1 = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated())
                .andReturn());
        long paymentId = p1.get("id").asLong();
        String gwOrderId = p1.get("gatewayOrderId").asText();

        String payload = webhookJson("PAYMENT_SUCCESS_WEBHOOK", gwOrderId, "cf_pay_wh_fence_1", "SUCCESS", "500.00");
        String ts = String.valueOf(System.currentTimeMillis());
        String sig = CashfreePaymentGatewayClient.computeHmacSha256Base64(ts + payload, TEST_SECRET);
        Map<String, String> headers = Map.of(
                "x-webhook-timestamp", ts,
                "x-webhook-signature", sig);

        AtomicInteger findByIdCalls = new AtomicInteger(0);
        CountDownLatch worker1ClaimedAndPaused = new CountDownLatch(1);
        CountDownLatch worker2Finished = new CountDownLatch(1);

        PaymentWebhookEventRepository repoProxy = (PaymentWebhookEventRepository) java.lang.reflect.Proxy.newProxyInstance(
                PaymentWebhookEventRepository.class.getClassLoader(),
                new Class<?>[] { PaymentWebhookEventRepository.class },
                (proxy, method, args) -> {
                    if ("findById".equals(method.getName()) && findByIdCalls.incrementAndGet() == 1) {
                        worker1ClaimedAndPaused.countDown();
                        assertThat(worker2Finished.await(10, TimeUnit.SECONDS)).isTrue();
                    }
                    try {
                        return method.invoke(paymentWebhookEventRepository, args);
                    } catch (java.lang.reflect.InvocationTargetException ex) {
                        throw ex.getTargetException();
                    }
                });

        PaymentService paymentServiceSpy = org.mockito.Mockito.spy(newPaymentServiceInstance(paymentGatewayProperties));
        PaymentWebhookService staleWorkerService = new PaymentWebhookService(
                repoProxy,
                paymentRepository,
                orderRepository,
                paymentServiceSpy,
                paymentGatewayProperties,
                List.of(cashfreeClient),
                transactionTemplate);

        LocalDateTime recoveredProcessedAt;
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Map<String, Object>> staleFuture = pool.submit(
                    () -> staleWorkerService.handleCashfreeWebhook(payload, headers));
            assertThat(worker1ClaimedAndPaused.await(10, TimeUnit.SECONDS)).isTrue();

            String eventId = cashfreeClient.parseWebhook(payload, headers).eventId();
            transactionTemplate.executeWithoutResult(tx -> {
                PaymentWebhookEvent claimed = paymentWebhookEventRepository.findByEventId(eventId).orElseThrow();
                claimed.setProcessedAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(10));
                paymentWebhookEventRepository.saveAndFlush(claimed);
            });

            Map<String, Object> recoveryRes = paymentWebhookService.handleCashfreeWebhook(payload, headers);
            assertThat(recoveryRes.get("status")).isEqualTo("PROCESSED");
            recoveredProcessedAt = paymentWebhookEventRepository.findByEventId(eventId).orElseThrow().getProcessedAt();
            worker2Finished.countDown();

            Map<String, Object> staleRes = staleFuture.get(10, TimeUnit.SECONDS);
            assertThat(staleRes.get("status")).isEqualTo("DUPLICATE_IGNORED");
        } finally {
            pool.shutdownNow();
        }

        verify(paymentServiceSpy, never()).applyAttemptOutcomeLocked(any(), any(), any(), any(), any());
        PaymentWebhookEvent finalEvent = paymentWebhookEventRepository
                .findByEventId(cashfreeClient.parseWebhook(payload, headers).eventId()).orElseThrow();
        assertThat(finalEvent.getProcessingStatus()).isEqualTo("PROCESSED");
        assertThat(finalEvent.getProcessedAt()).isEqualTo(recoveredProcessedAt);
        assertThat(paymentRepository.findById(paymentId).orElseThrow().getStatus()).isEqualTo("PAID");
        assertThat(orderRepository.findById(testOrder.getId()).orElseThrow().getStatus()).isEqualTo("CONFIRMED");
        assertThat(paymentAttemptRepository.findByPaymentIdOrderByCreatedAtAsc(paymentId)).hasSize(1);
    }

    @Test
    void concurrentDistinctAndDuplicateNewWebhookEventsClaimCleanly() throws Exception {
        doAnswer(inv -> {
            GatewayCreateOrderRequest req = inv.getArgument(0);
            return new GatewayOrderSession(
                    "CASHFREE", "SANDBOX", req.gatewayOrderId(), "cf_" + req.gatewayOrderId(),
                    "sess_" + req.gatewayOrderId(), "ACTIVE", req.amount(), "INR",
                    LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        }).when(cashfreeClient).createOrder(any());

        Order orderB = createOrder(customer, listing.getMarket(), listing, 1, new BigDecimal("250.00"), "UPI", "PENDING");
        Order orderC = createOrder(customer, listing.getMarket(), listing, 1, new BigDecimal("180.00"), "UPI", "PENDING");

        String gwA = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + testOrder.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated()).andReturn()).get("gatewayOrderId").asText();
        String gwB = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + orderB.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated()).andReturn()).get("gatewayOrderId").asText();
        String gwC = readJson(mockMvc.perform(post("/api/payments/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + orderC.getId() + ",\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isCreated()).andReturn()).get("gatewayOrderId").asText();

        String pA = webhookJson("PAYMENT_SUCCESS_WEBHOOK", gwA, "cf_pay_conc_a", "SUCCESS", "500.00");
        String pB = webhookJson("PAYMENT_SUCCESS_WEBHOOK", gwB, "cf_pay_conc_b", "SUCCESS", "250.00");
        String pC = webhookJson("PAYMENT_SUCCESS_WEBHOOK", gwC, "cf_pay_conc_c", "SUCCESS", "180.00");

        CountDownLatch ready = new CountDownLatch(4);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Integer>> tasks = List.of(
                    () -> { ready.countDown(); start.await(5, TimeUnit.SECONDS); return sendSignedWebhook(pA).andReturn().getResponse().getStatus(); },
                    () -> { ready.countDown(); start.await(5, TimeUnit.SECONDS); return sendSignedWebhook(pB).andReturn().getResponse().getStatus(); },
                    () -> { ready.countDown(); start.await(5, TimeUnit.SECONDS); return sendSignedWebhook(pC).andReturn().getResponse().getStatus(); },
                    () -> { ready.countDown(); start.await(5, TimeUnit.SECONDS); return sendSignedWebhook(pC).andReturn().getResponse().getStatus(); }
            );
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> t : tasks) {
                futures.add(pool.submit(t));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> f : futures) {
                codes.add(f.get(10, TimeUnit.SECONDS));
            }
            assertThat(codes.get(0)).isEqualTo(200);
            assertThat(codes.get(1)).isEqualTo(200);
            assertThat(List.of(codes.get(2), codes.get(3))).allMatch(c -> c == 200 || c == 409);
            assertThat(List.of(codes.get(2), codes.get(3))).contains(200);
        } finally {
            pool.shutdownNow();
        }

        assertThat(orderRepository.findById(testOrder.getId()).orElseThrow().getStatus()).isEqualTo("CONFIRMED");
        assertThat(orderRepository.findById(orderB.getId()).orElseThrow().getStatus()).isEqualTo("CONFIRMED");
        assertThat(orderRepository.findById(orderC.getId()).orElseThrow().getStatus()).isEqualTo("CONFIRMED");
        assertThat(paymentWebhookEventRepository.findByGatewayOrderIdOrderByCreatedAtDesc(gwC)).hasSize(1);
    }

    private PaymentService newPaymentServiceInstance(PaymentGatewayProperties props) {
        PaymentService instance = new PaymentService(
                paymentRepository,
                orderRepository,
                orderStatusHistoryRepository,
                paymentAttemptRepository,
                List.of(cashfreeClient),
                props,
                securityUtils,
                transactionTemplate);
        instance.setUserRepository(userRepository);
        return instance;
    }

    private PaymentGatewayProperties copyGatewayPropsWithTimeouts(long leaseSeconds, long waitTimeoutMs) {
        PaymentGatewayProperties copy = new PaymentGatewayProperties();
        copy.setGatewayProvider(paymentGatewayProperties.getGatewayProvider());
        copy.setEnvironment(paymentGatewayProperties.getEnvironment());
        copy.setGatewayKeyId(paymentGatewayProperties.getGatewayKeyId());
        copy.setGatewayKeySecret(paymentGatewayProperties.getGatewayKeySecret());
        copy.setWebhookSecret(paymentGatewayProperties.getWebhookSecret());
        copy.setInitiationLeaseSeconds(leaseSeconds);
        copy.setInitiationWaitTimeoutMs(waitTimeoutMs);
        copy.getCashfree().setBaseUrl(paymentGatewayProperties.getCashfree().getBaseUrl());
        copy.getCashfree().setApiVersion(paymentGatewayProperties.getCashfree().getApiVersion());
        copy.getCashfree().setSessionExpiryMinutes(paymentGatewayProperties.getCashfree().getSessionExpiryMinutes());
        return copy;
    }

    private void authenticateInThread(User actor, String role) {
        CustomUserDetails details = new CustomUserDetails(
                actor.getId(),
                actor.getFullName(),
                actor.getEmail(),
                actor.getMobile(),
                actor.getPassword(),
                "ACTIVE",
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }

    private org.springframework.test.web.servlet.ResultActions sendSignedWebhook(String payload) throws Exception {
        String ts = String.valueOf(System.currentTimeMillis());
        String sig = CashfreePaymentGatewayClient.computeHmacSha256Base64(ts + payload, TEST_SECRET);
        return mockMvc.perform(post("/api/payments/webhooks/cashfree")
                .header("x-webhook-timestamp", ts)
                .header("x-webhook-signature", sig)
                .contentType(MediaType.APPLICATION_JSON)
                .characterEncoding(StandardCharsets.UTF_8.name())
                .content(payload));
    }

    private String webhookJson(
            String eventType,
            String gatewayOrderId,
            String cfPaymentId,
            String paymentStatus,
            String amount) {
        return """
                {
                  "data": {
                    "order": {
                      "order_id": "%s",
                      "order_amount": %s,
                      "order_currency": "INR"
                    },
                    "payment": {
                      "cf_payment_id": "%s",
                      "payment_status": "%s",
                      "payment_amount": %s,
                      "payment_currency": "INR",
                      "payment_message": "Simulated gateway outcome",
                      "payment_time": "2026-12-10T12:20:00+05:30",
                      "bank_reference": "UTRTEST001",
                      "payment_group": "upi",
                      "payment_method": { "upi": { "channel": "intent" } }
                    }
                  },
                  "type": "%s",
                  "event_time": "2026-12-10T12:20:00+05:30"
                }
                """.formatted(gatewayOrderId, amount, cfPaymentId, paymentStatus, amount, eventType);
    }

    private Order createOrder(
            User buyer,
            Market market,
            VendorListing itemListing,
            int qty,
            BigDecimal total,
            String method,
            String paymentStatus) {
        Order order = new Order();
        order.setOrderNumber("ORD-CF-" + System.nanoTime());
        order.setUser(buyer);
        order.setMarket(market);
        order.setDeliveryFullName(buyer.getFullName());
        order.setDeliveryMobileNumber(buyer.getMobile());
        order.setDeliveryHouseNo("12");
        order.setDeliveryStreetArea("Madhapur");
        order.setDeliveryCity("Hyderabad");
        order.setDeliveryState("Telangana");
        order.setDeliveryPinCode("500081");
        order.setSubtotal(total);
        order.setDeliveryFee(BigDecimal.ZERO);
        order.setDiscountAmount(BigDecimal.ZERO);
        order.setTotalAmount(total);
        order.setStatus("PENDING");
        order.setPaymentMethod(method);
        order.setPaymentStatus(paymentStatus);

        OrderItem item = new OrderItem();
        item.setOrder(order);
        item.setVendorListing(itemListing);
        item.setProductName(itemListing.getProduct().getName());
        item.setUnit(itemListing.getUnit());
        item.setQuantity(qty);
        item.setUnitPrice(itemListing.getPrice());
        item.setSubtotal(total);
        order.getItems().add(item);

        Order saved = orderRepository.save(order);

        OrderDelivery delivery = new OrderDelivery();
        delivery.setOrder(saved);
        delivery.setStatus("UNASSIGNED");
        orderDeliveryRepository.save(delivery);

        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrder(saved);
        history.setNewStatus("PENDING");
        history.setChangedBy(buyer);
        history.setDescription("Order created");
        orderStatusHistoryRepository.save(history);

        return saved;
    }

    private Role ensureRole(String name) {
        return roleRepository.findByNameIgnoreCase(name)
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName(name);
                    return roleRepository.save(r);
                });
    }

    private User createUser(String fullName, String email, String mobile, String rawPassword, Role role) {
        User user = new User();
        user.setFullName(fullName);
        user.setEmail(email);
        user.setMobile(mobile);
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setStatus("ACTIVE");
        user = userRepository.save(user);

        UserRole ur = new UserRole();
        ur.setId(new UserRoleId(user.getId(), role.getId()));
        ur.setUser(user);
        ur.setRole(role);
        userRoleRepository.save(ur);
        return user;
    }

    private String login(String email, String password, boolean adminPortal) {
        LoginRequestDTO req = new LoginRequestDTO();
        req.setEmailOrMobile(email);
        req.setPassword(password);
        return adminPortal
                ? authService.loginAdmin(req).getToken()
                : authService.loginCustomer(req).getToken();
    }

    private JsonNode readJson(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
