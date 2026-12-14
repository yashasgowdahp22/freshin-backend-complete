package com.freshin.backend.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.ChangePasswordRequestDTO;
import com.freshin.backend.dto.requestDTO.LoginRequestDTO;
import com.freshin.backend.dto.requestDTO.RegisterRequestDTO;
import com.freshin.backend.dto.responseDTO.LoginResponseDTO;
import com.freshin.backend.dto.responseDTO.UserResponseDTO;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Role;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.UserRole;
import com.freshin.backend.entity.UserRoleId;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.RoleRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.UserRoleRepository;
import com.freshin.backend.security.CustomUserDetails;
import com.freshin.backend.security.JwtService;
import com.freshin.backend.security.SecurityUtils;

import io.jsonwebtoken.JwtException;

@Service
public class AuthService {

    private static final String BEARER_PREFIX = "Bearer ";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserRoleRepository userRoleRepository;
    private final MarketRepository marketRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final SecurityUtils securityUtils;
    private final TokenRevocationService tokenRevocationService;

    public AuthService(
            UserRepository userRepository,
            RoleRepository roleRepository,
            UserRoleRepository userRoleRepository,
            MarketRepository marketRepository,
            PasswordEncoder passwordEncoder,
            AuthenticationManager authenticationManager,
            JwtService jwtService,
            SecurityUtils securityUtils,
            TokenRevocationService tokenRevocationService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userRoleRepository = userRoleRepository;
        this.marketRepository = marketRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.securityUtils = securityUtils;
        this.tokenRevocationService = tokenRevocationService;
    }

    @Transactional
    public LoginResponseDTO register(RegisterRequestDTO request) {
        String email = request.getEmail().trim().toLowerCase();
        String mobile = request.getMobile().replaceAll("\\s+", "");

        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists.");
        }
        if (userRepository.existsByMobile(mobile)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this mobile number already exists.");
        }

        Market preferredMarket = resolveMarket(request.getPreferredMarketId(), request.getPreferredMarketCode());

        User user = new User();
        user.setFullName(request.getFullName().trim());
        user.setEmail(email);
        user.setMobile(mobile);
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setPreferredMarket(preferredMarket);
        user.setPreferredPaymentMethod("UPI");
        user.setThemePreference(normalizeTheme(request.getThemePreference()));
        user.setStatus("ACTIVE");

        User savedUser = userRepository.save(user);

        Role customerRole = roleRepository.findByNameIgnoreCase("CUSTOMER")
                .orElseGet(() -> {
                    Role role = new Role();
                    role.setName("CUSTOMER");
                    role.setDescription("Customer Portal user");
                    return roleRepository.save(role);
                });

        UserRole userRole = new UserRole();
        userRole.setId(new UserRoleId(savedUser.getId(), customerRole.getId()));
        userRole.setUser(savedUser);
        userRole.setRole(customerRole);
        userRoleRepository.save(userRole);

        CustomUserDetails userDetails = new CustomUserDetails(
                savedUser.getId(),
                savedUser.getFullName(),
                savedUser.getEmail(),
                savedUser.getMobile(),
                savedUser.getPassword(),
                savedUser.getStatus(),
                savedUser.getTokenVersion() != null ? savedUser.getTokenVersion() : 0,
                List.of(() -> "ROLE_CUSTOMER"));

        return buildLoginResponse(savedUser, userDetails);
    }

    @Transactional(readOnly = true)
    public LoginResponseDTO loginCustomer(LoginRequestDTO request) {
        return authenticateAndIssueToken(request.resolveIdentifier(), request.getPassword(), false);
    }

    @Transactional(readOnly = true)
    public LoginResponseDTO loginAdmin(LoginRequestDTO request) {
        return authenticateAndIssueToken(request.resolveIdentifier(), request.getPassword(), true);
    }

    public void logout(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith(BEARER_PREFIX)) {
            throw new InsufficientAuthenticationException("Authentication is required.");
        }
        String token = authorizationHeader.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            throw new InsufficientAuthenticationException("Authentication is required.");
        }

        CustomUserDetails currentUser = securityUtils.getCurrentUser();
        Long tokenUserId;
        String tokenSubject;
        LocalDateTime expiresAt;
        try {
            tokenUserId = jwtService.extractUserId(token);
            tokenSubject = jwtService.extractUsername(token);
            expiresAt = jwtService.extractExpirationDateTime(token);
        } catch (JwtException | IllegalArgumentException ex) {
            throw new InsufficientAuthenticationException("Invalid or expired authentication token.", ex);
        }

        if (!Objects.equals(tokenUserId, currentUser.getId())
                || tokenSubject == null
                || !tokenSubject.equalsIgnoreCase(currentUser.getUsername())) {
            throw new AccessDeniedException("You do not have permission to revoke this token.");
        }

        tokenRevocationService.revokeToken(token, currentUser.getId(), expiresAt);
        tokenRevocationService.purgeExpiredTokensQuietly();
    }

    @Transactional(readOnly = true)
    public UserResponseDTO getCurrentUser() {
        CustomUserDetails current = securityUtils.getCurrentUser();
        User user = userRepository.findById(current.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found."));
        return toUserResponseDTO(user, current.getRoleNames());
    }

    @Transactional
    public void changePassword(ChangePasswordRequestDTO request) {
        Long currentUserId = securityUtils.getCurrentUserId();
        User user = userRepository.findById(currentUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found."));

        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPassword())) {
            throw new BadCredentialsException("Current password is incorrect.");
        }
        if (passwordEncoder.matches(request.getNewPassword(), user.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "New password must differ from current password.");
        }

        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);
    }

    private LoginResponseDTO authenticateAndIssueToken(String identifier, String rawPassword, boolean requireAdmin) {
        String normalizedIdentifier = identifier == null ? "" : identifier.trim();
        if (normalizedIdentifier.matches("^[0-9\\s]+$")) {
            normalizedIdentifier = normalizedIdentifier.replaceAll("\\s+", "");
        }

        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(normalizedIdentifier, rawPassword));

        CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
        if (requireAdmin && !userDetails.hasRole("ADMIN")) {
            throw new AccessDeniedException("Admin role is required.");
        }

        User user = userRepository.findById(userDetails.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found."));

        return buildLoginResponse(user, userDetails);
    }

    private Market resolveMarket(Long marketId, String marketCode) {
        if (marketId != null) {
            return marketRepository.findById(marketId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Preferred market not found."));
        }
        if (marketCode != null && !marketCode.isBlank()) {
            return marketRepository.findByCodeIgnoreCase(marketCode.trim())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Preferred market not found."));
        }
        return marketRepository.findByCodeIgnoreCase("hyd").orElse(null);
    }

    private LoginResponseDTO buildLoginResponse(User user, CustomUserDetails userDetails) {
        List<String> roles = userDetails.getRoleNames();
        String primaryRole = roles.contains("ADMIN") ? "ADMIN" : (roles.isEmpty() ? "CUSTOMER" : roles.get(0));

        LoginResponseDTO response = new LoginResponseDTO();
        response.setToken(jwtService.generateToken(userDetails));
        response.setTokenType("Bearer");
        response.setExpiresAt(jwtService.calculateExpiryDateTime());
        response.setUserId(user.getId());
        response.setFullName(user.getFullName());
        response.setEmail(user.getEmail());
        response.setMobile(user.getMobile());
        response.setRole(primaryRole);
        response.setPreferredMarketId(user.getPreferredMarket() != null ? user.getPreferredMarket().getId() : null);
        response.setPreferredPaymentMethod(user.getPreferredPaymentMethod());
        response.setThemePreference(user.getThemePreference());
        response.setUser(toUserResponseDTO(user, roles));
        return response;
    }

    public UserResponseDTO toUserResponseDTO(User user, List<String> roles) {
        UserResponseDTO dto = new UserResponseDTO();
        dto.setId(user.getId());
        dto.setFullName(user.getFullName());
        dto.setEmail(user.getEmail());
        dto.setMobile(user.getMobile());
        dto.setRoles(roles);
        dto.setRole(roles.contains("ADMIN") ? "ADMIN" : (roles.isEmpty() ? "CUSTOMER" : roles.get(0)));
        dto.setStatus(user.getStatus());
        if (user.getPreferredMarket() != null) {
            dto.setPreferredMarketId(user.getPreferredMarket().getId());
            dto.setPreferredMarketCode(user.getPreferredMarket().getCode());
            dto.setPreferredMarketName(user.getPreferredMarket().getLabel());
        }
        dto.setPreferredPaymentMethod(user.getPreferredPaymentMethod());
        dto.setUpiId(user.getUpiId());
        dto.setThemePreference(user.getThemePreference());
        dto.setCreatedAt(user.getCreatedAt());
        dto.setUpdatedAt(user.getUpdatedAt());
        return dto;
    }

    private String normalizeTheme(String rawTheme) {
        return "DARK".equalsIgnoreCase(rawTheme) ? "DARK" : "LIGHT";
    }
}
