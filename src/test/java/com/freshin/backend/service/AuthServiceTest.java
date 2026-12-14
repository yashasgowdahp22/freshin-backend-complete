package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.ChangePasswordRequestDTO;
import com.freshin.backend.dto.requestDTO.LoginRequestDTO;
import com.freshin.backend.dto.requestDTO.RegisterRequestDTO;
import com.freshin.backend.dto.responseDTO.LoginResponseDTO;
import com.freshin.backend.entity.Role;
import com.freshin.backend.entity.User;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.RoleRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.UserRoleRepository;
import com.freshin.backend.security.CustomUserDetails;
import com.freshin.backend.security.JwtProperties;
import com.freshin.backend.security.JwtService;
import com.freshin.backend.security.SecurityUtils;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private RoleRepository roleRepository;
    @Mock
    private UserRoleRepository userRoleRepository;
    @Mock
    private MarketRepository marketRepository;
    @Mock
    private AuthenticationManager authenticationManager;
    @Mock
    private SecurityUtils securityUtils;
    @Mock
    private TokenRevocationService tokenRevocationService;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        JwtProperties props = new JwtProperties();
        props.setSecret("fresh-in-test-only-jwt-secret-key-at-least-32-bytes");
        props.setExpirationMs(3_600_000L);
        jwtService = new JwtService(props);
        try {
            var initMethod = JwtService.class.getDeclaredMethod("init");
            initMethod.setAccessible(true);
            initMethod.invoke(jwtService);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
        authService = new AuthService(
                userRepository,
                roleRepository,
                userRoleRepository,
                marketRepository,
                passwordEncoder,
                authenticationManager,
                jwtService,
                securityUtils,
                tokenRevocationService);
    }

    @Test
    void registerHashesPasswordWithBcryptAndIssuesCustomerJwt() {
        RegisterRequestDTO req = new RegisterRequestDTO();
        req.setFullName("Ananya Rao");
        req.setEmail("ANANYA@fresh.in");
        req.setMobile("9876543210");
        req.setPassword("Fresh1234");
        req.setThemePreference("dark");

        Role customerRole = new Role();
        customerRole.setId(1L);
        customerRole.setName("CUSTOMER");

        when(userRepository.existsByEmailIgnoreCase("ananya@fresh.in")).thenReturn(false);
        when(userRepository.existsByMobile("9876543210")).thenReturn(false);
        when(marketRepository.findByCodeIgnoreCase("hyd")).thenReturn(Optional.empty());
        when(roleRepository.findByNameIgnoreCase("CUSTOMER")).thenReturn(Optional.of(customerRole));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(10L);
            return u;
        });

        LoginResponseDTO res = authService.register(req);

        assertThat(res.getToken()).isNotBlank();
        assertThat(res.getRole()).isEqualTo("CUSTOMER");
        assertThat(res.getEmail()).isEqualTo("ananya@fresh.in");
        assertThat(res.getThemePreference()).isEqualTo("DARK");
        assertThat(jwtService.extractUserId(res.getToken())).isEqualTo(10L);
    }

    @Test
    void registerRejectsDuplicateEmail() {
        RegisterRequestDTO req = new RegisterRequestDTO();
        req.setFullName("Ananya Rao");
        req.setEmail("ananya@fresh.in");
        req.setMobile("9876543210");
        req.setPassword("Fresh1234");

        when(userRepository.existsByEmailIgnoreCase("ananya@fresh.in")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(req))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("409 CONFLICT");
    }

    @Test
    void adminLoginRejectsCustomerOnlyAccount() {
        LoginRequestDTO req = new LoginRequestDTO();
        req.setEmail("customer@fresh.in");
        req.setPassword("Fresh1234");

        CustomUserDetails customerDetails = new CustomUserDetails(
                2L,
                "Customer",
                "customer@fresh.in",
                "9876543210",
                "hash",
                "ACTIVE",
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));

        when(authenticationManager.authenticate(any()))
                .thenReturn(new UsernamePasswordAuthenticationToken(customerDetails, null, customerDetails.getAuthorities()));

        assertThatThrownBy(() -> authService.loginAdmin(req))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void changePasswordVerifiesCurrentPasswordAndHashesNewPassword() {
        User user = new User();
        user.setId(5L);
        user.setPassword(passwordEncoder.encode("OldPass123"));

        when(securityUtils.getCurrentUserId()).thenReturn(5L);
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));

        ChangePasswordRequestDTO wrongReq = new ChangePasswordRequestDTO();
        wrongReq.setCurrentPassword("WrongPass1");
        wrongReq.setNewPassword("NewPass123");

        assertThatThrownBy(() -> authService.changePassword(wrongReq))
                .isInstanceOf(BadCredentialsException.class);

        ChangePasswordRequestDTO validReq = new ChangePasswordRequestDTO();
        validReq.setCurrentPassword("OldPass123");
        validReq.setNewPassword("NewPass123");

        authService.changePassword(validReq);
        assertThat(passwordEncoder.matches("NewPass123", user.getPassword())).isTrue();
    }

    @Test
    void logoutRevokesAuthenticatedUsersOwnTokenAndCleansExpired() {
        CustomUserDetails user = new CustomUserDetails(
                11L,
                "Ananya Rao",
                "ananya@fresh.in",
                "9876543210",
                "hash",
                "ACTIVE",
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
        String token = jwtService.generateToken(user);

        when(securityUtils.getCurrentUser()).thenReturn(user);

        authService.logout("Bearer " + token);

        verify(tokenRevocationService).revokeToken(eq(token), eq(11L), any(LocalDateTime.class));
        verify(tokenRevocationService).purgeExpiredTokensQuietly();
    }

    @Test
    void logoutRejectsCrossUserTokenRevocation() {
        CustomUserDetails userA = new CustomUserDetails(
                11L,
                "User A",
                "a@fresh.in",
                "9876543211",
                "hash",
                "ACTIVE",
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
        CustomUserDetails userB = new CustomUserDetails(
                12L,
                "User B",
                "b@fresh.in",
                "9876543212",
                "hash",
                "ACTIVE",
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
        String userBToken = jwtService.generateToken(userB);

        when(securityUtils.getCurrentUser()).thenReturn(userA);

        assertThatThrownBy(() -> authService.logout("Bearer " + userBToken))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(tokenRevocationService);
    }

    @Test
    void logoutRejectsMissingOrMalformedBearerHeader() {
        assertThatThrownBy(() -> authService.logout(null))
                .isInstanceOf(InsufficientAuthenticationException.class);
        assertThatThrownBy(() -> authService.logout("Basic abc"))
                .isInstanceOf(InsufficientAuthenticationException.class);
        assertThatThrownBy(() -> authService.logout("Bearer   "))
                .isInstanceOf(InsufficientAuthenticationException.class);
        verifyNoInteractions(tokenRevocationService);
    }
}
