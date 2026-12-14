package com.freshin.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.freshin.backend.dto.requestDTO.LoginRequestDTO;
import com.freshin.backend.entity.PasswordResetToken;
import com.freshin.backend.entity.PortalType;
import com.freshin.backend.entity.Role;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.UserRole;
import com.freshin.backend.entity.UserRoleId;
import com.freshin.backend.repository.PasswordResetTokenRepository;
import com.freshin.backend.repository.RoleRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.UserRoleRepository;
import com.freshin.backend.service.AuthService;
import com.freshin.backend.service.PasswordResetService;
import com.freshin.backend.service.TokenRevocationService;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
    "app.mail.enabled=true",
    "app.mail.from=no-reply@fresh.in",
    "app.password-reset.customer-url=http://localhost:8081/reset-password",
    "app.password-reset.admin-url=http://localhost:5175/reset-password",
    "app.password-reset.expiry-minutes=15",
    "app.password-reset.cooldown-seconds=60"
})
class PasswordResetIntegrationTest {

    private static final Pattern TOKEN_PATTERN = Pattern.compile("token=([A-Za-z0-9_\\-]+)");

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRoleRepository userRoleRepository;
    @Autowired
    private PasswordResetTokenRepository passwordResetTokenRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private AuthService authService;
    @Autowired
    private PasswordResetService passwordResetService;
    @Autowired
    private TokenRevocationService tokenRevocationService;

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    @MockitoBean
    private JavaMailSender javaMailSender;

    private MockMvc mockMvc;
    private User customerUser;
    private User adminUser;
    private String customerJwt;
    private String adminJwt;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        reset(javaMailSender);
        passwordResetService.clearCooldownCache();
        passwordResetTokenRepository.deleteAll();
        userRoleRepository.deleteAll();
        userRepository.deleteAll();

        Role customerRole = ensureRole("CUSTOMER");
        Role adminRole = ensureRole("ADMIN");

        customerUser = createUser("Reset Customer", "resetcust@fresh.in", "9876543001", "CustPass12", customerRole);
        adminUser = createUser("Reset Admin", "resetadmin@fresh.in", "9876543002", "AdminPass12", adminRole);

        LoginRequestDTO cLogin = new LoginRequestDTO();
        cLogin.setEmailOrMobile("resetcust@fresh.in");
        cLogin.setPassword("CustPass12");
        customerJwt = authService.loginCustomer(cLogin).getToken();

        LoginRequestDTO aLogin = new LoginRequestDTO();
        aLogin.setEmailOrMobile("resetadmin@fresh.in");
        aLogin.setPassword("AdminPass12");
        adminJwt = authService.loginAdmin(aLogin).getToken();
    }

    @Test
    void customerForgotVerifyAndResetPasswordUpdatesPasswordInvalidatesOldJwtsAndEnforcesSingleUse() throws Exception {
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "resetcust@fresh.in"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(containsString("If an account matches")))
                .andExpect(jsonPath("$.expiresInMinutes").value(15))
                .andExpect(jsonPath("$.cooldownSeconds").value(60));

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender, timeout(5000).times(1)).send(mailCaptor.capture());
        SimpleMailMessage sent = mailCaptor.getValue();
        assertThat(sent.getTo()).containsExactly("resetcust@fresh.in");
        assertThat(sent.getText()).contains("http://localhost:8081/reset-password?token=");

        String rawToken = extractTokenFromEmail(sent.getText());
        String expectedHash = tokenRevocationService.hashToken(rawToken);
        List<PasswordResetToken> stored = passwordResetTokenRepository.findAll();
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).getTokenHash()).isEqualTo(expectedHash);
        assertThat(stored.get(0).getTokenHash()).isNotEqualTo(rawToken);
        assertThat(stored.get(0).getPortalType()).isEqualTo(PortalType.CUSTOMER);

        // Verify valid token
        mockMvc.perform(post("/api/auth/verify-reset-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));

        // Reset password
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawToken + "\",\"newPassword\":\"NewCustPass99\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(containsString("reset successfully")));

        // Single-use enforcement: reusing token fails with 409 TOKEN_USED
        mockMvc.perform(post("/api/auth/verify-reset-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawToken + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TOKEN_USED"));

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawToken + "\",\"newPassword\":\"AnotherPass99\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TOKEN_USED"));

        // Previous customer JWT is now rejected due to tokenVersion increment
        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerJwt))
                .andExpect(status().isUnauthorized());

        User reloaded = userRepository.findById(customerUser.getId()).orElseThrow();
        assertThat(reloaded.getTokenVersion()).isEqualTo(1);

        // Old password rejected; new password works and returns usable JWT
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"emailOrMobile\":\"resetcust@fresh.in\",\"password\":\"CustPass12\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"emailOrMobile\":\"resetcust@fresh.in\",\"password\":\"NewCustPass99\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void adminForgotAndResetPasswordEnforcesPortalIsolationAndRevokesAdminSessions() throws Exception {
        // Customer-only email cannot trigger an admin reset email
        mockMvc.perform(post("/api/admin/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"resetcust@fresh.in\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(containsString("If an account matches")));
        verifyNoInteractions(javaMailSender);

        // Admin email triggers admin reset link
        mockMvc.perform(post("/api/admin/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"resetadmin@fresh.in\"}"))
                .andExpect(status().isOk());

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender, timeout(5000).times(1)).send(mailCaptor.capture());
        assertThat(mailCaptor.getValue().getText()).contains("http://localhost:5175/reset-password?token=");
        String adminResetToken = extractTokenFromEmail(mailCaptor.getValue().getText());

        // Customer endpoints must reject admin reset token
        mockMvc.perform(post("/api/auth/verify-reset-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + adminResetToken + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TOKEN_INVALID"));

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + adminResetToken + "\",\"newPassword\":\"HijackPass99\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TOKEN_INVALID"));

        // Admin completes reset
        mockMvc.perform(post("/api/admin/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + adminResetToken + "\",\"newPassword\":\"NewAdminPass99\"}"))
                .andExpect(status().isOk());

        // Previous admin JWT must now be rejected
        mockMvc.perform(get("/api/admin/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
                .andExpect(status().isUnauthorized());

        // New admin password works
        mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"emailOrMobile\":\"resetadmin@fresh.in\",\"password\":\"NewAdminPass99\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @Test
    void unknownEmailReturnsUniformResponseAndEnforces60SecondCooldown() throws Exception {
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"missing@fresh.in\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(containsString("If an account matches")))
                .andExpect(jsonPath("$.expiresInMinutes").value(15))
                .andExpect(jsonPath("$.cooldownSeconds").value(60));

        verifyNoInteractions(javaMailSender);
        assertThat(passwordResetTokenRepository.count()).isZero();

        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"missing@fresh.in\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.retryAfterSeconds").isNumber());
    }

    @Test
    void expiredResetTokenIsRejectedWith410Gone() throws Exception {
        String rawToken = "expired-raw-token-value-123";
        PasswordResetToken expired = new PasswordResetToken();
        expired.setUser(customerUser);
        expired.setPortalType(PortalType.CUSTOMER);
        expired.setTokenHash(tokenRevocationService.hashToken(rawToken));
        expired.setCreatedAt(LocalDateTime.now().minusMinutes(20));
        expired.setExpiresAt(LocalDateTime.now().minusMinutes(5));
        passwordResetTokenRepository.save(expired);

        mockMvc.perform(post("/api/auth/verify-reset-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawToken + "\"}"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("TOKEN_EXPIRED"));

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawToken + "\",\"newPassword\":\"NewCustPass99\"}"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("TOKEN_EXPIRED"));
    }

    @Test
    void smtpFailureReturnsUniform200WithoutLeakingAccountOrLeavingUsableToken() throws Exception {
        CountDownLatch sendAttempted = new CountDownLatch(1);
        AtomicReference<String> mailThreadName = new AtomicReference<>();

        doAnswer(invocation -> {
            mailThreadName.set(Thread.currentThread().getName());
            sendAttempted.countDown();
            throw new MailSendException("SMTP server unavailable");
        }).when(javaMailSender).send(any(SimpleMailMessage.class));

        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"resetcust@fresh.in\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(containsString("If an account matches")));

        assertThat(sendAttempted.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mailThreadName.get()).startsWith("fresh-mail-");

        long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (passwordResetTokenRepository.count() > 0 && System.nanoTime() < deadlineNanos) {
            Thread.sleep(20L);
        }
        assertThat(passwordResetTokenRepository.count()).isZero();
    }

    @Test
    void legacyJwtWithoutTokenVersionWorksBeforeResetAndIsRejectedAfterReset() throws Exception {
        Instant now = Instant.now();
        String legacyJwt = Jwts.builder()
                .id("legacy-jti-1")
                .subject("resetcust@fresh.in")
                .claim("userId", customerUser.getId())
                .claim("roles", List.of("CUSTOMER"))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(300)))
                .signWith(Keys.hmacShaKeyFor(jwtSecret.trim().getBytes(StandardCharsets.UTF_8)))
                .compact();

        // Works while DB token_version == 0
        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + legacyJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("resetcust@fresh.in"));

        // Trigger and complete password reset
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"resetcust@fresh.in\"}"))
                .andExpect(status().isOk());

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender, timeout(5000).times(1)).send(mailCaptor.capture());
        String rawToken = extractTokenFromEmail(mailCaptor.getValue().getText());

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawToken + "\",\"newPassword\":\"UpdatedPass99\"}"))
                .andExpect(status().isOk());

        // Legacy JWT without tokenVersion is now rejected because DB token_version is 1
        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + legacyJwt))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void changePasswordKeepsExistingSessionAndTokenVersionSeparateFromReset() throws Exception {
        mockMvc.perform(post("/api/auth/change-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"CustPass12\",\"newPassword\":\"ChangedPass99\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerJwt))
                .andExpect(status().isOk());

        User reloaded = userRepository.findById(customerUser.getId()).orElseThrow();
        assertThat(reloaded.getTokenVersion()).isZero();
    }

    @Test
    void concurrentForgotPasswordRequestsAllowOnlyOneTokenAndEnforceCooldown() throws Exception {
        int threads = 8;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                tasks.add(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(post("/api/auth/forgot-password")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"email\":\"resetcust@fresh.in\"}"))
                            .andReturn()
                            .getResponse()
                            .getStatus();
                });
            }

            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> task : tasks) {
                futures.add(pool.submit(task));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(10, TimeUnit.SECONDS));
            }

            assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
            assertThat(statuses.stream().filter(s -> s == 429).count()).isEqualTo(threads - 1);
            assertThat(passwordResetTokenRepository.count()).isEqualTo(1L);
            verify(javaMailSender, timeout(5000).times(1)).send(any(SimpleMailMessage.class));
        } finally {
            pool.shutdownNow();
        }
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

    private String extractTokenFromEmail(String emailBody) {
        Matcher matcher = TOKEN_PATTERN.matcher(emailBody);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }
}
