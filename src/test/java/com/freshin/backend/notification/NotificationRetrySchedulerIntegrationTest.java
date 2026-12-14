package com.freshin.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import com.freshin.backend.entity.CustomerNotificationPreference;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.NotificationChannel;
import com.freshin.backend.entity.NotificationDelivery;
import com.freshin.backend.entity.NotificationDeliveryStatus;
import com.freshin.backend.entity.NotificationType;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.User;
import com.freshin.backend.repository.CustomerNotificationPreferenceRepository;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.NotificationDeliveryRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.UserRepository;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.notifications.retry.scheduler-enabled=true",
        "app.notifications.retry.initial-delay-ms=40",
        "app.notifications.retry.fixed-delay-ms=60",
        "app.notifications.sms.enabled=true",
        "app.notifications.sms.provider=mock",
        "app.notifications.async-dispatch=false"
})
class NotificationRetrySchedulerIntegrationTest {

    @Autowired
    private ApplicationContext applicationContext;
    @Autowired
    private NotificationDeliveryRepository deliveryRepository;
    @Autowired
    private CustomerNotificationPreferenceRepository preferenceRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private MarketRepository marketRepository;

    @AfterEach
    void cleanup() {
        deliveryRepository.deleteAll();
        preferenceRepository.deleteAll();
        orderRepository.deleteAll();
        userRepository.deleteAll();
        marketRepository.deleteAll();
    }

    @Test
    void scheduledRetryProcessorAutomaticallyPicksUpDueFailedDeliveriesWhenEnabled() throws Exception {
        assertThat(applicationContext.getBeansOfType(NotificationRetryScheduler.class)).hasSize(1);

        Market market = new Market();
        market.setCode("SCH");
        market.setName("Hyderabad");
        market.setLabel("Hyderabad, Telangana");
        market.setHubName("Main Hub");
        market.setCity("Hyderabad");
        market.setState("Telangana");
        market.setPincode("500009");
        market.setActive(true);
        market = marketRepository.saveAndFlush(market);

        User user = new User();
        user.setFullName("Scheduler Customer");
        user.setEmail("sched@fresh.in");
        user.setMobile("9876541234");
        user.setPassword("hashed-pass");
        user.setStatus("ACTIVE");
        user = userRepository.saveAndFlush(user);

        CustomerNotificationPreference pref = new CustomerNotificationPreference();
        pref.setUser(user);
        pref.setInAppEnabled(true);
        pref.setSmsEnabled(true);
        pref.setWhatsappEnabled(false);
        preferenceRepository.saveAndFlush(pref);

        Order order = new Order();
        order.setOrderNumber("ORD-SCHED-1");
        order.setUser(user);
        order.setMarket(market);
        order.setDeliveryFullName(user.getFullName());
        order.setDeliveryMobileNumber(user.getMobile());
        order.setDeliveryHouseNo("1");
        order.setDeliveryStreetArea("Street");
        order.setDeliveryCity("Hyderabad");
        order.setDeliveryState("Telangana");
        order.setDeliveryPinCode("500009");
        order.setSubtotal(new BigDecimal("100.00"));
        order.setDeliveryFee(BigDecimal.ZERO);
        order.setDiscountAmount(BigDecimal.ZERO);
        order.setTotalAmount(new BigDecimal("100.00"));
        order.setStatus("PENDING");
        order.setPaymentMethod("COD");
        order.setPaymentStatus("COD_PENDING");
        order = orderRepository.saveAndFlush(order);

        NotificationDelivery due = new NotificationDelivery();
        due.setUser(user);
        due.setOrder(order);
        due.setEventKey("SCHED_EVENT:1");
        due.setNotificationType(NotificationType.ORDER_PLACED);
        due.setChannel(NotificationChannel.SMS);
        due.setDeliveryStatus(NotificationDeliveryStatus.FAILED);
        due.setAttemptCount(1);
        due.setMaxAttempts(3);
        due.setProviderName("MOCK_SMS");
        due.setNextRetryAt(LocalDateTime.now().minusSeconds(5));
        due = deliveryRepository.saveAndFlush(due);

        NotificationDelivery terminal = new NotificationDelivery();
        terminal.setUser(user);
        terminal.setOrder(order);
        terminal.setEventKey("SCHED_EVENT:2");
        terminal.setNotificationType(NotificationType.ORDER_PLACED);
        terminal.setChannel(NotificationChannel.WHATSAPP);
        terminal.setDeliveryStatus(NotificationDeliveryStatus.PERMANENTLY_FAILED);
        terminal.setAttemptCount(3);
        terminal.setMaxAttempts(3);
        terminal.setProviderName("MOCK_WHATSAPP");
        terminal = deliveryRepository.saveAndFlush(terminal);

        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        NotificationDelivery updated = deliveryRepository.findById(due.getId()).orElseThrow();
        while (updated.getDeliveryStatus() == NotificationDeliveryStatus.FAILED && System.nanoTime() < deadline) {
            Thread.sleep(50);
            updated = deliveryRepository.findById(due.getId()).orElseThrow();
        }

        assertThat(updated.getDeliveryStatus()).isEqualTo(NotificationDeliveryStatus.ACCEPTED);
        assertThat(updated.getAttemptCount()).isEqualTo(2);
        assertThat(updated.getProviderReferenceId()).startsWith("mock_sms_");

        NotificationDelivery terminalAfter = deliveryRepository.findById(terminal.getId()).orElseThrow();
        assertThat(terminalAfter.getDeliveryStatus()).isEqualTo(NotificationDeliveryStatus.PERMANENTLY_FAILED);
        assertThat(terminalAfter.getAttemptCount()).isEqualTo(3);

        List<NotificationDelivery> all = deliveryRepository.findByOrderIdOrderByCreatedAtDescIdDesc(order.getId());
        assertThat(all).hasSize(2);
    }
}
