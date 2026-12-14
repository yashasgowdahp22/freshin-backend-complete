package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.DeliveryAssignmentRequestDTO;
import com.freshin.backend.dto.requestDTO.DeliveryPartnerRequestDTO;
import com.freshin.backend.dto.requestDTO.PaymentRequestDTO;
import com.freshin.backend.dto.requestDTO.PaymentVerificationRequestDTO;
import com.freshin.backend.dto.responseDTO.DeliveryPartnerResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderDeliveryResponseDTO;
import com.freshin.backend.dto.responseDTO.PaymentResponseDTO;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.User;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.OrderStatusHistoryRepository;
import com.freshin.backend.repository.PaymentRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.security.CustomUserDetails;
import com.freshin.backend.security.SecurityUtils;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class PaymentAndDeliveryServiceTest {

    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private OrderStatusHistoryRepository orderStatusHistoryRepository;
    @Autowired
    private SecurityUtils securityUtils;
    @Autowired
    private DeliveryPartnerService deliveryPartnerService;
    @Autowired
    private OrderDeliveryService orderDeliveryService;
    @Autowired
    private MarketRepository marketRepository;
    @Autowired
    private UserRepository userRepository;

    private User customer;
    private User intruder;
    private User admin;
    private Order order;

    @BeforeEach
    void setUp() {
        Market market = new Market();
        market.setCode("BLR");
        market.setName("Bengaluru");
        market.setLabel("Bengaluru, Karnataka");
        market.setHubName("KR Market Hub");
        market.setCity("Bengaluru");
        market.setState("Karnataka");
        market.setPincode("560002");
        market.setActive(true);
        market = marketRepository.save(market);

        customer = saveUser("Priya Nair", "priya.pay@fresh.in", "9876502001", market);
        intruder = saveUser("Other User", "other.pay@fresh.in", "9876502002", market);
        admin = saveUser("Ops Admin", "admin.pay@fresh.in", "9876502003", market);

        order = new Order();
        order.setOrderNumber("ORD-TEST-PAY1");
        order.setUser(customer);
        order.setMarket(market);
        order.setDeliveryFullName("Priya Nair");
        order.setDeliveryMobileNumber("9876502001");
        order.setDeliveryHouseNo("14");
        order.setDeliveryStreetArea("Indiranagar");
        order.setDeliveryCity("Bengaluru");
        order.setDeliveryState("Karnataka");
        order.setDeliveryPinCode("560038");
        order.setSubtotal(new BigDecimal("350.00"));
        order.setDeliveryFee(BigDecimal.ZERO);
        order.setDiscountAmount(BigDecimal.ZERO);
        order.setTotalAmount(new BigDecimal("350.00"));
        order.setStatus("PENDING");
        order.setPaymentMethod("UPI");
        order.setPaymentStatus("PENDING");
        order = orderRepository.save(order);
    }

    @Test
    void unconfiguredGatewayRejectsOnlinePaymentWith503WhileAllowingCod() {
        PaymentService unconfiguredService = new PaymentService(
                paymentRepository, orderRepository, orderStatusHistoryRepository, securityUtils, "", "", "");

        authenticate(customer, "CUSTOMER");
        PaymentRequestDTO upiReq = new PaymentRequestDTO();
        upiReq.setOrderId(order.getId());
        upiReq.setPaymentMethod("UPI");
        upiReq.setUpiApp("GPay");

        assertThatThrownBy(() -> unconfiguredService.initiatePayment(upiReq))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));

        PaymentRequestDTO codReq = new PaymentRequestDTO();
        codReq.setOrderId(order.getId());
        codReq.setPaymentMethod("COD");
        PaymentResponseDTO codResponse = unconfiguredService.initiatePayment(codReq);
        assertThat(codResponse.getStatus()).isEqualTo("COD_PENDING");
        assertThat(codResponse.getVerified()).isFalse();
    }

    @Test
    void configuredGatewayVerifiesHmacSignatureRejectsTamperingAndEnforcesOwnership() {
        String testSecret = "test_gateway_secret_value_for_hmac_verification";
        PaymentService configuredService = new PaymentService(
                paymentRepository,
                orderRepository,
                orderStatusHistoryRepository,
                securityUtils,
                "RAZORPAY_TEST",
                "rzp_test_key",
                testSecret
        );

        authenticate(intruder, "CUSTOMER");
        PaymentRequestDTO unauthorizedReq = new PaymentRequestDTO();
        unauthorizedReq.setOrderId(order.getId());
        unauthorizedReq.setPaymentMethod("UPI");
        unauthorizedReq.setUpiApp("PhonePe");

        assertThatThrownBy(() -> configuredService.initiatePayment(unauthorizedReq))
                .isInstanceOf(AccessDeniedException.class);

        authenticate(customer, "CUSTOMER");
        PaymentResponseDTO initiated = configuredService.initiatePayment(unauthorizedReq);
        assertThat(initiated.getStatus()).isEqualTo("PENDING");
        assertThat(initiated.getGatewayOrderId()).startsWith("pg_ord_");

        PaymentVerificationRequestDTO badSig = new PaymentVerificationRequestDTO();
        badSig.setPaymentId(initiated.getId());
        badSig.setGatewayOrderId(initiated.getGatewayOrderId());
        badSig.setGatewayPaymentId("pay_12345");
        badSig.setGatewaySignature("0000invalidhexsignature");

        assertThatThrownBy(() -> configuredService.verifyPayment(badSig))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        // Initiate fresh attempt and verify with genuine HMAC-SHA256
        PaymentResponseDTO retry = configuredService.initiatePayment(unauthorizedReq);
        String validSignature = PaymentService.computeHmacSha256Hex(
                retry.getGatewayOrderId() + "|pay_98765", testSecret);

        PaymentVerificationRequestDTO validReq = new PaymentVerificationRequestDTO();
        validReq.setPaymentId(retry.getId());
        validReq.setGatewayOrderId(retry.getGatewayOrderId());
        validReq.setGatewayPaymentId("pay_98765");
        validReq.setGatewaySignature(validSignature);

        PaymentResponseDTO verified = configuredService.verifyPayment(validReq);
        assertThat(verified.getStatus()).isEqualTo("PAID");
        assertThat(verified.getVerified()).isTrue();

        Order updatedOrder = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(updatedOrder.getPaymentStatus()).isEqualTo("PAID");
        assertThat(updatedOrder.getStatus()).isEqualTo("CONFIRMED");
    }

    @Test
    void deliveryPartnerAssignmentUpdatesBusyStatusAndReleasesOnDelivery() {
        authenticate(admin, "ADMIN");
        DeliveryPartnerRequestDTO partnerReq = new DeliveryPartnerRequestDTO();
        partnerReq.setName("Suresh Kumar");
        partnerReq.setPhone("9876509988");
        partnerReq.setVehicleType("Electric Scooter");
        partnerReq.setServiceZone("Indiranagar");
        DeliveryPartnerResponseDTO partner = deliveryPartnerService.createPartner(partnerReq);
        assertThat(partner.getStatus()).isEqualTo("AVAILABLE");

        DeliveryAssignmentRequestDTO assignReq = new DeliveryAssignmentRequestDTO();
        assignReq.setDeliveryPartnerId(partner.getId());
        OrderDeliveryResponseDTO assigned = orderDeliveryService.assignOrUpdateDelivery(order.getId(), assignReq);
        assertThat(assigned.getStatus()).isEqualTo("ASSIGNED");
        assertThat(deliveryPartnerService.getPartnerById(partner.getId()).getStatus()).isEqualTo("BUSY");

        DeliveryAssignmentRequestDTO deliverReq = new DeliveryAssignmentRequestDTO();
        deliverReq.setStatus("DELIVERED");
        OrderDeliveryResponseDTO delivered = orderDeliveryService.assignOrUpdateDelivery(order.getId(), deliverReq);
        assertThat(delivered.getStatus()).isEqualTo("DELIVERED");
        assertThat(delivered.getDeliveredAt()).isNotNull();
        assertThat(deliveryPartnerService.getPartnerById(partner.getId()).getStatus()).isEqualTo("AVAILABLE");
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus()).isEqualTo("DELIVERED");
    }

    private User saveUser(String name, String email, String mobile, Market market) {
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
