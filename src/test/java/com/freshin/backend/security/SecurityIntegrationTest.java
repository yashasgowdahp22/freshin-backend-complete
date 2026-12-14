package com.freshin.backend.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;

import com.freshin.backend.dto.requestDTO.LoginRequestDTO;
import com.freshin.backend.dto.requestDTO.RegisterRequestDTO;
import com.freshin.backend.dto.responseDTO.LoginResponseDTO;
import com.freshin.backend.entity.Role;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.UserRole;
import com.freshin.backend.entity.UserRoleId;
import com.freshin.backend.repository.RoleRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.UserRoleRepository;
import com.freshin.backend.service.AuthService;

import jakarta.validation.Valid;

@SpringBootTest
@ActiveProfiles("test")
class SecurityIntegrationTest {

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
    private AuthService authService;

    private MockMvc mockMvc;
    private String customerToken;
    private String adminToken;
    private Long customerId;

    @TestConfiguration
    static class SecurityProbeConfig {
        @Bean
        SecurityProbeController securityProbeController(SecurityUtils securityUtils) {
            return new SecurityProbeController(securityUtils);
        }
    }

    @RestController
    static class SecurityProbeController {
        private final SecurityUtils securityUtils;

        SecurityProbeController(SecurityUtils securityUtils) {
            this.securityUtils = securityUtils;
        }

        @GetMapping("/api/orders/owner-check/{ownerId}")
        public Map<String, Object> checkOwner(@PathVariable Long ownerId) {
            securityUtils.requireCustomerOwnership(ownerId);
            return Map.of("allowed", true);
        }
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        userRoleRepository.deleteAll();
        userRepository.deleteAll();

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

        User customer = new User();
        customer.setFullName("Customer One");
        customer.setEmail("cust1@fresh.in");
        customer.setMobile("9876543211");
        customer.setPassword(passwordEncoder.encode("Secret123"));
        customer.setStatus("ACTIVE");
        customer = userRepository.save(customer);
        customerId = customer.getId();

        UserRole cur = new UserRole();
        cur.setId(new UserRoleId(customer.getId(), customerRole.getId()));
        cur.setUser(customer);
        cur.setRole(customerRole);
        userRoleRepository.save(cur);

        User admin = new User();
        admin.setFullName("Admin One");
        admin.setEmail("admin1@fresh.in");
        admin.setMobile("9876543299");
        admin.setPassword(passwordEncoder.encode("Admin1234"));
        admin.setStatus("ACTIVE");
        admin = userRepository.save(admin);

        UserRole aur = new UserRole();
        aur.setId(new UserRoleId(admin.getId(), adminRole.getId()));
        aur.setUser(admin);
        aur.setRole(adminRole);
        userRoleRepository.save(aur);

        LoginRequestDTO cLogin = new LoginRequestDTO();
        cLogin.setEmailOrMobile("9876543211");
        cLogin.setPassword("Secret123");
        customerToken = authService.loginCustomer(cLogin).getToken();

        LoginRequestDTO aLogin = new LoginRequestDTO();
        aLogin.setEmail("admin1@fresh.in");
        aLogin.setPassword("Admin1234");
        adminToken = authService.loginAdmin(aLogin).getToken();
    }

    @Test
    void publicCatalogAllowsUnauthenticatedAccess() throws Exception {
        mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());
    }

    @Test
    void protectedEndpointRejectsUnauthenticatedWith401Json() throws Exception {
        mockMvc.perform(get("/api/profile"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void customerRegistrationAndMobileLoginFlowWorks() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "New Shopper",
                                  "email": "shopper@fresh.in",
                                  "mobile": "9812345678",
                                  "password": "Password12"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.role").value("CUSTOMER"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "emailOrMobile": "9812345678",
                                  "password": "Password12"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("shopper@fresh.in"));
    }

    @Test
    void customerCannotAccessAdminEndpointsAndAdminCan() throws Exception {
        mockMvc.perform(get("/api/admin/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/api/admin/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalOrders").isNumber());
    }

    @Test
    void customerOwnershipBlocksCrossCustomerAccess() throws Exception {
        mockMvc.perform(get("/api/orders/owner-check/" + customerId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true));

        mockMvc.perform(get("/api/orders/owner-check/" + (customerId + 999))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void blockedCustomerTokenIsRejectedEvenIfSignatureValid() throws Exception {
        User customer = userRepository.findById(customerId).orElseThrow();
        customer.setStatus("BLOCKED");
        userRepository.save(customer);

        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void corsPreflightAllowsConfiguredOriginsAndRejectsUnknownOrigin() throws Exception {
        List<String> allowedOrigins = List.of(
                "http://localhost:5173",
                "http://localhost:5175",
                "http://localhost:8081",
                "http://localhost:19006",
                "https://fresh-in-customer.vercel.app");

        for (String origin : allowedOrigins) {
            mockMvc.perform(options("/api/auth/forgot-password")
                            .header(HttpHeaders.ORIGIN, origin)
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization,Content-Type"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin))
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
        }

        mockMvc.perform(options("/api/auth/forgot-password")
                        .header(HttpHeaders.ORIGIN, "https://untrusted.example.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }
}
