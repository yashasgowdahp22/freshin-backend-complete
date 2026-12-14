package com.freshin.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freshin.backend.dto.requestDTO.LoginRequestDTO;
import com.freshin.backend.entity.RevokedToken;
import com.freshin.backend.entity.Role;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.UserRole;
import com.freshin.backend.entity.UserRoleId;
import com.freshin.backend.repository.RevokedTokenRepository;
import com.freshin.backend.repository.RoleRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.UserRoleRepository;
import com.freshin.backend.service.AuthService;
import com.freshin.backend.service.TokenRevocationService;

@SpringBootTest
@ActiveProfiles("test")
class JwtLogoutIntegrationTest {

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRoleRepository userRoleRepository;
    @Autowired
    private RevokedTokenRepository revokedTokenRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private AuthService authService;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private TokenRevocationService tokenRevocationService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MockMvc mockMvc;

    private User customerOne;
    private User customerTwo;
    private User adminUser;
    private String customerOneToken;
    private String customerTwoToken;
    private String adminToken;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        revokedTokenRepository.deleteAll();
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

        customerOne = createUserWithRole("Customer One", "cust1.logout@fresh.in", "9876500001", "Secret123", customerRole);
        customerTwo = createUserWithRole("Customer Two", "cust2.logout@fresh.in", "9876500002", "Secret123", customerRole);
        adminUser = createUserWithRole("Admin One", "admin.logout@fresh.in", "9876500099", "Admin1234", adminRole);

        customerOneToken = loginCustomer("cust1.logout@fresh.in", "Secret123");
        customerTwoToken = loginCustomer("cust2.logout@fresh.in", "Secret123");
        adminToken = loginAdmin("admin.logout@fresh.in", "Admin1234");
    }

    private User createUserWithRole(String name, String email, String mobile, String rawPassword, Role role) {
        User user = new User();
        user.setFullName(name);
        user.setEmail(email);
        user.setMobile(mobile);
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setStatus("ACTIVE");
        user = userRepository.save(user);

        UserRole userRole = new UserRole();
        userRole.setId(new UserRoleId(user.getId(), role.getId()));
        userRole.setUser(user);
        userRole.setRole(role);
        userRoleRepository.save(userRole);
        return user;
    }

    private String loginCustomer(String emailOrMobile, String password) {
        LoginRequestDTO req = new LoginRequestDTO();
        req.setEmailOrMobile(emailOrMobile);
        req.setPassword(password);
        return authService.loginCustomer(req).getToken();
    }

    private String loginAdmin(String emailOrMobile, String password) {
        LoginRequestDTO req = new LoginRequestDTO();
        req.setEmailOrMobile(emailOrMobile);
        req.setPassword(password);
        return authService.loginAdmin(req).getToken();
    }

    @Test
    void validTokensWorkBeforeLogoutAndAreRejectedAfterLogoutWithOnlySha256Stored() throws Exception {
        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerOneToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("cust1.logout@fresh.in"));

        mockMvc.perform(get("/api/admin/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalOrders").isNumber());

        // Customer logout
        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerOneToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loggedOut").value(true))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());

        // Customer token reuse returns 401
        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerOneToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Admin logout
        mockMvc.perform(post("/api/admin/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loggedOut").value(true))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());

        // Admin token reuse returns 401
        mockMvc.perform(get("/api/admin/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Verify raw JWTs are never persisted and only 64-char SHA-256 hashes exist
        List<RevokedToken> records = revokedTokenRepository.findAll();
        assertThat(records).hasSize(2);
        assertThat(records).allSatisfy(record -> {
            assertThat(record.getTokenHash()).hasSize(64);
            assertThat(record.getTokenHash()).matches("^[0-9a-f]{64}$");
            assertThat(record.getTokenHash()).doesNotContain(customerOneToken);
            assertThat(record.getTokenHash()).doesNotContain(adminToken);
            assertThat(record.getExpiresAt()).isNotNull();
            assertThat(record.getRevokedAt()).isNotNull();
        });
    }

    @Test
    void sequentialAndConcurrentDuplicateLogoutAreHandledSafelyWithoutHttp500() throws Exception {
        // Concurrent duplicate logout attempts with the same customer token
        int threads = 6;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            Callable<Integer> task = () -> {
                ready.countDown();
                start.await();
                MvcResult res = mockMvc.perform(post("/api/auth/logout")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerOneToken))
                        .andReturn();
                return res.getResponse().getStatus();
            };
            results.add(executor.submit(task));
        }

        ready.await();
        start.countDown();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> future : results) {
            statuses.add(future.get());
        }
        executor.shutdown();

        assertThat(statuses).allMatch(code -> code == 200 || code == 401);
        assertThat(statuses).contains(200);
        assertThat(statuses).doesNotContain(500);
        assertThat(revokedTokenRepository.count()).isEqualTo(1L);

        // Subsequent duplicate logout returns 401 and keeps exactly 1 record
        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerOneToken))
                .andExpect(status().isUnauthorized());
        assertThat(revokedTokenRepository.count()).isEqualTo(1L);

        // Concurrent admin logout check
        mockMvc.perform(post("/api/admin/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isUnauthorized());
        assertThat(revokedTokenRepository.count()).isEqualTo(2L);
    }

    @Test
    void missingInvalidAndExpiredTokensAreRejectedAndRoleBoundariesEnforced() throws Exception {
        // Missing tokens on protected and logout endpoints
        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/admin/auth/logout"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/profile"))
                .andExpect(status().isUnauthorized());

        // Invalid / tampered tokens
        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.token"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerOneToken + "tampered"))
                .andExpect(status().isUnauthorized());

        // Expired token
        JwtProperties shortProps = new JwtProperties();
        shortProps.setSecret("fresh-in-test-only-jwt-secret-key-at-least-32-bytes-long");
        shortProps.setExpirationMs(1L);
        JwtService shortJwtService = new JwtService(shortProps);
        shortJwtService.init();
        String expiredToken = shortJwtService.generateToken(new CustomUserDetails(
                customerOne.getId(),
                customerOne.getFullName(),
                customerOne.getEmail(),
                customerOne.getMobile(),
                customerOne.getPassword(),
                customerOne.getStatus(),
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
        Thread.sleep(25L);

        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized());

        // Customer cannot access admin APIs or admin logout
        mockMvc.perform(get("/api/admin/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerOneToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerOneToken))
                .andExpect(status().isForbidden());

        // Admin can access authorized admin APIs
        mockMvc.perform(get("/api/admin/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void freshLoginAfterLogoutProducesUsableTokenAndRevocationIsIsolatedPerToken() throws Exception {
        // Revoke customerOne's token
        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerOneToken))
                .andExpect(status().isOk());

        // CustomerTwo's token remains unaffected
        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerTwoToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("cust2.logout@fresh.in"));

        // Immediate fresh login for customerOne over HTTP works and creates a usable token
        MvcResult reloginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "emailOrMobile": "cust1.logout@fresh.in",
                                  "password": "Secret123"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn();
        String newCustomerToken = objectMapper.readTree(reloginRes.getResponse().getContentAsString())
                .get("token").asText();

        assertThat(newCustomerToken).isNotEqualTo(customerOneToken);

        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + newCustomerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("cust1.logout@fresh.in"));

        // Old token stays rejected
        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerOneToken))
                .andExpect(status().isUnauthorized());

        // Same for admin re-login after logout
        mockMvc.perform(post("/api/admin/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        MvcResult adminRelogin = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "emailOrMobile": "admin.logout@fresh.in",
                                  "password": "Admin1234"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String newAdminToken = objectMapper.readTree(adminRelogin.getResponse().getContentAsString())
                .get("token").asText();

        mockMvc.perform(get("/api/admin/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + newAdminToken))
                .andExpect(status().isOk());
    }

    @Test
    void expiredCleanupDeletesOnlyExpiredRecordsAndUserDeletionCascadesRevokedTokens() throws Exception {
        // Seed an already-expired revoked token record
        RevokedToken expiredRecord = new RevokedToken();
        expiredRecord.setTokenHash("0".repeat(64));
        expiredRecord.setUser(customerTwo);
        expiredRecord.setExpiresAt(LocalDateTime.now().minusMinutes(10));
        expiredRecord.setRevokedAt(LocalDateTime.now().minusHours(1));
        revokedTokenRepository.saveAndFlush(expiredRecord);

        // Logout customerOne -> revokes active token & purges expired record
        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerOneToken))
                .andExpect(status().isOk());

        // Expired record was cleaned up, active revocation record for customerOne remains
        assertThat(revokedTokenRepository.existsByTokenHash("0".repeat(64))).isFalse();
        assertThat(revokedTokenRepository.existsByTokenHash(tokenRevocationService.hashToken(customerOneToken))).isTrue();
        assertThat(revokedTokenRepository.countByUserId(customerOne.getId())).isEqualTo(1L);

        // Verify ON DELETE CASCADE removes revoked_tokens rows when user is deleted
        userRoleRepository.deleteAll(userRoleRepository.findByUserIdWithRole(customerOne.getId()));
        userRepository.deleteById(customerOne.getId());
        userRepository.flush();

        assertThat(revokedTokenRepository.countByUserId(customerOne.getId())).isZero();
        assertThat(revokedTokenRepository.existsByTokenHash(tokenRevocationService.hashToken(customerOneToken))).isFalse();
    }
}
