package com.freshin.backend.exception;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;

import com.freshin.backend.dto.requestDTO.LoginRequestDTO;
import com.freshin.backend.entity.Role;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.UserRole;
import com.freshin.backend.entity.UserRoleId;
import com.freshin.backend.repository.RoleRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.UserRoleRepository;
import com.freshin.backend.service.AuthService;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class GlobalExceptionHandlerIntegrationTest {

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

    @TestConfiguration
    static class ExceptionProbeConfig {
        @Bean
        ExceptionProbeController exceptionProbeController() {
            return new ExceptionProbeController();
        }
    }

    @RestController
    @RequestMapping("/api/test-errors")
    static class ExceptionProbeController {

        @GetMapping("/not-found")
        public void notFound() {
            throw new ResourceNotFoundException("Catalog item not found");
        }

        @GetMapping("/duplicate")
        public void duplicate() {
            throw new DuplicateResourceException("Coupon code already exists");
        }

        @GetMapping("/stock")
        public void insufficientStock() {
            throw new InsufficientStockException("Only 2 boxes left in stock");
        }

        @GetMapping("/coupon")
        public void invalidCoupon() {
            throw new InvalidCouponException("Coupon expired");
        }

        @GetMapping("/order-state")
        public void invalidOrderState() {
            throw new InvalidOrderStateException("Order is already dispatched");
        }

        @GetMapping("/forbidden-op")
        public void forbiddenOp() {
            throw new AccessDeniedOperationException("Operation restricted to owner");
        }

        @GetMapping("/payment-unavailable")
        public void paymentUnavailable() {
            throw new PaymentProcessingException(HttpStatus.SERVICE_UNAVAILABLE, "Gateway not configured");
        }

        @GetMapping("/sql-conflict")
        public void sqlConflict() {
            throw new DataIntegrityViolationException("Duplicate entry 'secret' for key 'users.uk_user_email'");
        }

        @GetMapping("/unexpected")
        public void unexpected() {
            throw new IllegalStateException("Internal JDBC pool detail jwtSecret=xyz should never leak");
        }
    }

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

        User user = userRepository.findByEmailIgnoreCase("err.cust@fresh.in")
                .orElseGet(() -> {
                    User u = new User();
                    u.setFullName("Error Tester");
                    u.setEmail("err.cust@fresh.in");
                    u.setMobile("9876548888");
                    u.setPassword(passwordEncoder.encode("Secret123"));
                    u.setStatus("ACTIVE");
                    return userRepository.save(u);
                });

        if (!userRoleRepository.existsByUserIdAndRoleNameIgnoreCase(user.getId(), "CUSTOMER")) {
            UserRole ur = new UserRole();
            ur.setId(new UserRoleId(user.getId(), customerRole.getId()));
            ur.setUser(user);
            ur.setRole(customerRole);
            userRoleRepository.save(ur);
        }

        LoginRequestDTO login = new LoginRequestDTO();
        login.setEmailOrMobile("err.cust@fresh.in");
        login.setPassword("Secret123");
        customerToken = authService.loginCustomer(login).getToken();
    }

    @Test
    void returnsStructured400ValidationErrorsWithoutSensitiveDetails() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "A",
                                  "email": "not-an-email",
                                  "mobile": "12345",
                                  "password": "weak"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.path").value("/api/auth/register"))
                .andExpect(jsonPath("$.validationErrors.fullName").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.email").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.mobile").isNotEmpty())
                .andExpect(jsonPath("$.validationErrors.password").isNotEmpty())
                .andExpect(content().string(not(containsString("Exception"))));
    }

    @Test
    void handlesMalformedJsonTypeMismatchParameterBoundsAndUnsupportedMethod() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Malformed JSON request body or invalid field value"));

        mockMvc.perform(get("/api/products/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'id'"));

        mockMvc.perform(get("/api/products").param("size", "500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.size").isNotEmpty());

        mockMvc.perform(delete("/api/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405));
    }

    @Test
    void handlesAllCustomDomainExceptionsDataConflictAndSafe500Fallback() throws Exception {
        mockMvc.perform(get("/api/test-errors/not-found")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Catalog item not found"));

        mockMvc.perform(get("/api/test-errors/duplicate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        mockMvc.perform(get("/api/test-errors/stock")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Only 2 boxes left in stock"));

        mockMvc.perform(get("/api/test-errors/coupon")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/api/test-errors/order-state")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        mockMvc.perform(get("/api/test-errors/forbidden-op")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/api/test-errors/payment-unavailable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));

        mockMvc.perform(get("/api/test-errors/sql-conflict")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(content().string(not(containsString("uk_user_email"))));

        mockMvc.perform(get("/api/test-errors/unexpected")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.message").value("An unexpected server error occurred. Please try again later."))
                .andExpect(content().string(not(containsString("jwtSecret"))))
                .andExpect(content().string(not(containsString("JDBC"))));
    }

    @Test
    void handlesBadLoginCredentialsAndMissingResourceConsistently() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "emailOrMobile": "err.cust@fresh.in",
                                  "password": "WrongPassword9"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Invalid credentials"));

        mockMvc.perform(get("/api/orders/999999")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Order not found"));
    }
}
