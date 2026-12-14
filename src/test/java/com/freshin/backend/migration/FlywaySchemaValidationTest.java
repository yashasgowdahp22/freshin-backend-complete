package com.freshin.backend.migration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.freshin.backend.repository.CategoryRepository;
import com.freshin.backend.repository.CustomerNotificationPreferenceRepository;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.NotificationDeliveryRepository;
import com.freshin.backend.repository.NotificationRepository;
import com.freshin.backend.repository.PasswordResetTokenRepository;
import com.freshin.backend.repository.PaymentAttemptRepository;
import com.freshin.backend.repository.PaymentWebhookEventRepository;
import com.freshin.backend.repository.RoleRepository;
import com.freshin.backend.repository.StoreSettingsRepository;
import com.freshin.backend.repository.SubcategoryRepository;
import com.freshin.backend.repository.UserRepository;

@SpringBootTest
@ActiveProfiles("flyway-test")
class FlywaySchemaValidationTest {

    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private MarketRepository marketRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private SubcategoryRepository subcategoryRepository;
    @Autowired
    private StoreSettingsRepository storeSettingsRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordResetTokenRepository passwordResetTokenRepository;
    @Autowired
    private PaymentAttemptRepository paymentAttemptRepository;
    @Autowired
    private PaymentWebhookEventRepository paymentWebhookEventRepository;
    @Autowired
    private NotificationRepository notificationRepository;
    @Autowired
    private CustomerNotificationPreferenceRepository customerNotificationPreferenceRepository;
    @Autowired
    private NotificationDeliveryRepository notificationDeliveryRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void flywayMigrationsExecuteCleanlyPassHibernateValidateAndSeedCoreReferenceData() {
        assertThat(roleRepository.findByNameIgnoreCase("CUSTOMER")).isPresent();
        assertThat(roleRepository.findByNameIgnoreCase("ADMIN")).isPresent();

        assertThat(marketRepository.findByActiveTrueOrderByIdAsc())
                .extracting(m -> m.getCode())
                .containsExactlyInAnyOrder("HYD", "BLR", "MUM", "DEL", "CHN");

        assertThat(categoryRepository.findByEnabledTrueOrderByNameAsc())
                .hasSize(4)
                .extracting(c -> c.getName())
                .containsExactlyInAnyOrder("Fruits", "Vegetables", "Dry Fruits", "Combos");

        assertThat(subcategoryRepository.count()).isEqualTo(8L);

        assertThat(storeSettingsRepository.findTopByOrderByIdAsc())
                .isPresent()
                .get()
                .satisfies(settings -> {
                    assertThat(settings.getStoreName()).isEqualTo("Fresh.in");
                    assertThat(settings.getFreeDeliveryThreshold()).isEqualByComparingTo("299.00");
                    assertThat(settings.getStandardDeliveryFee()).isEqualByComparingTo("39.00");
                    assertThat(settings.getSameDayCutoffHour()).isEqualTo(14);
                });

        // No fake users or hardcoded admin accounts are seeded by V2 migration
        assertThat(userRepository.count()).isZero();
        assertThat(passwordResetTokenRepository.count()).isZero();
        assertThat(paymentAttemptRepository.count()).isZero();
        assertThat(paymentWebhookEventRepository.count()).isZero();
        assertThat(notificationRepository.count()).isZero();
        assertThat(customerNotificationPreferenceRepository.count()).isZero();
        assertThat(notificationDeliveryRepository.count()).isZero();

        List<String> versions = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = TRUE AND version IS NOT NULL ORDER BY installed_rank ASC",
                String.class);
        assertThat(versions).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10");
    }
}
