package com.freshin.backend.config;

import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.freshin.backend.entity.Role;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.UserRole;
import com.freshin.backend.entity.UserRoleId;
import com.freshin.backend.repository.RoleRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.UserRoleRepository;

@Component
public class DataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserRoleRepository userRoleRepository;
    private final PasswordEncoder passwordEncoder;
    private final String seedAdminEmail;
    private final String seedAdminPassword;
    private final String seedAdminName;

    public DataInitializer(
            UserRepository userRepository,
            RoleRepository roleRepository,
            UserRoleRepository userRoleRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.seed.admin-email:}") String seedAdminEmail,
            @Value("${app.seed.admin-password:}") String seedAdminPassword,
            @Value("${app.seed.admin-name:Fresh.in Marketplace Admin}") String seedAdminName) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userRoleRepository = userRoleRepository;
        this.passwordEncoder = passwordEncoder;
        this.seedAdminEmail = seedAdminEmail != null ? seedAdminEmail.trim() : "";
        this.seedAdminPassword = seedAdminPassword != null ? seedAdminPassword : "";
        this.seedAdminName = seedAdminName != null && !seedAdminName.isBlank()
                ? seedAdminName.trim()
                : "Fresh.in Marketplace Admin";
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (seedAdminEmail.isEmpty() || seedAdminPassword.isBlank()) {
            return;
        }
        if (seedAdminPassword.length() < 8) {
            log.warn("Skipping initial admin bootstrap because SEED_ADMIN_PASSWORD must be at least 8 characters.");
            return;
        }

        String normalizedEmail = seedAdminEmail.toLowerCase(Locale.ROOT);
        Role adminRole = roleRepository.findByNameIgnoreCase("ADMIN")
                .orElseGet(() -> {
                    Role role = new Role();
                    role.setName("ADMIN");
                    role.setDescription("Marketplace administrator");
                    return roleRepository.save(role);
                });

        User existing = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);
        if (existing != null) {
            if (!userRoleRepository.existsByUserIdAndRoleNameIgnoreCase(existing.getId(), "ADMIN")) {
                UserRole userRole = new UserRole();
                userRole.setId(new UserRoleId(existing.getId(), adminRole.getId()));
                userRole.setUser(existing);
                userRole.setRole(adminRole);
                userRoleRepository.save(userRole);
                log.info("Granted ADMIN role to existing user {}", normalizedEmail);
            }
            return;
        }

        User admin = new User();
        admin.setFullName(seedAdminName);
        admin.setEmail(normalizedEmail);
        admin.setMobile("9000000001");
        admin.setPassword(passwordEncoder.encode(seedAdminPassword));
        admin.setPreferredPaymentMethod("UPI");
        admin.setThemePreference("LIGHT");
        admin.setStatus("ACTIVE");
        User savedAdmin = userRepository.save(admin);

        UserRole userRole = new UserRole();
        userRole.setId(new UserRoleId(savedAdmin.getId(), adminRole.getId()));
        userRole.setUser(savedAdmin);
        userRole.setRole(adminRole);
        userRoleRepository.save(userRole);
        log.info("Bootstrapped initial ADMIN user {}", normalizedEmail);
    }
}

