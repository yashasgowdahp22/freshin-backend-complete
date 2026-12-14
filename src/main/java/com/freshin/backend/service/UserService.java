package com.freshin.backend.service;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.CustomerStatusUpdateRequestDTO;
import com.freshin.backend.dto.requestDTO.ProfileUpdateRequestDTO;
import com.freshin.backend.dto.responseDTO.CustomerSummaryResponseDTO;
import com.freshin.backend.dto.responseDTO.UserResponseDTO;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.User;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.UserRoleRepository;
import com.freshin.backend.security.SecurityUtils;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final MarketRepository marketRepository;
    private final OrderRepository orderRepository;
    private final AuthService authService;
    private final SecurityUtils securityUtils;

    public UserService(
            UserRepository userRepository,
            UserRoleRepository userRoleRepository,
            MarketRepository marketRepository,
            OrderRepository orderRepository,
            AuthService authService,
            SecurityUtils securityUtils) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.marketRepository = marketRepository;
        this.orderRepository = orderRepository;
        this.authService = authService;
        this.securityUtils = securityUtils;
    }

    @Transactional(readOnly = true)
    public UserResponseDTO getCurrentProfile() {
        return authService.getCurrentUser();
    }

    @Transactional
    public UserResponseDTO updateCurrentProfile(ProfileUpdateRequestDTO request) {
        Long userId = securityUtils.getCurrentUserId();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        if (hasText(request.getFullName())) {
            user.setFullName(request.getFullName().trim());
        }

        if (hasText(request.getEmail())) {
            String normalizedEmail = request.getEmail().trim().toLowerCase(Locale.ROOT);
            if (userRepository.existsByEmailIgnoreCaseAndIdNot(normalizedEmail, userId)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already in use");
            }
            user.setEmail(normalizedEmail);
        }

        if (hasText(request.getMobile())) {
            String normalizedMobile = request.getMobile().trim();
            if (userRepository.existsByMobileAndIdNot(normalizedMobile, userId)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Mobile number is already in use");
            }
            user.setMobile(normalizedMobile);
        }

        if (request.getPreferredMarketId() != null) {
            Market market = marketRepository.findById(request.getPreferredMarketId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Market not found"));
            if (!Boolean.TRUE.equals(market.getActive())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected market is not active");
            }
            user.setPreferredMarket(market);
        } else if (hasText(request.getPreferredMarketCode())) {
            Market market = marketRepository.findByCodeIgnoreCase(request.getPreferredMarketCode().trim())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Market not found"));
            if (!Boolean.TRUE.equals(market.getActive())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected market is not active");
            }
            user.setPreferredMarket(market);
        }

        if (hasText(request.getPreferredPaymentMethod())) {
            user.setPreferredPaymentMethod(normalizePaymentPreference(request.getPreferredPaymentMethod()));
        }

        if (request.getUpiId() != null) {
            String trimmedUpi = request.getUpiId().trim();
            user.setUpiId(trimmedUpi.isEmpty() ? null : trimmedUpi);
        }

        if (hasText(request.getThemePreference())) {
            user.setThemePreference(request.getThemePreference().trim().toUpperCase(Locale.ROOT));
        }

        User saved = userRepository.save(user);
        List<String> roles = userRoleRepository.findByUserIdWithRole(saved.getId())
                .stream()
                .map(ur -> ur.getRole().getName())
                .toList();
        return authService.toUserResponseDTO(saved, roles);
    }

    @Transactional(readOnly = true)
    public List<CustomerSummaryResponseDTO> getAllCustomers() {
        List<User> customers = userRepository.findByRoleName("CUSTOMER");
        Map<Long, OrderStats> statsByUser = loadCustomerOrderStats();
        return customers.stream()
                .map(user -> toCustomerSummaryDTO(user, statsByUser.get(user.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public CustomerSummaryResponseDTO getCustomerById(Long customerId) {
        User user = findUserById(customerId);
        if (!userRoleRepository.existsByUserIdAndRoleNameIgnoreCase(customerId, "CUSTOMER")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer not found");
        }
        OrderStats stats = loadCustomerOrderStats().get(customerId);
        return toCustomerSummaryDTO(user, stats);
    }

    @Transactional
    public CustomerSummaryResponseDTO updateCustomerStatus(
            Long customerId,
            CustomerStatusUpdateRequestDTO request) {
        User user = findUserById(customerId);
        if (userRoleRepository.existsByUserIdAndRoleNameIgnoreCase(customerId, "ADMIN")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Administrator accounts cannot be modified via customer status endpoint");
        }
        if (!userRoleRepository.existsByUserIdAndRoleNameIgnoreCase(customerId, "CUSTOMER")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer not found");
        }

        user.setStatus(request.getStatus().trim().toUpperCase(Locale.ROOT));
        User saved = userRepository.save(user);
        OrderStats stats = loadCustomerOrderStats().get(customerId);
        return toCustomerSummaryDTO(saved, stats);
    }

    public User findUserById(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }

    private Map<Long, OrderStats> loadCustomerOrderStats() {
        Map<Long, OrderStats> statsMap = new HashMap<>();
        for (Object[] row : orderRepository.aggregateCustomerOrderStats()) {
            if (row[0] instanceof Number userIdNum) {
                long totalOrders = row[1] instanceof Number countNum ? countNum.longValue() : 0L;
                BigDecimal totalSpend = row[2] instanceof BigDecimal spend ? spend : BigDecimal.ZERO;
                statsMap.put(userIdNum.longValue(), new OrderStats(totalOrders, totalSpend));
            }
        }
        return statsMap;
    }

    private CustomerSummaryResponseDTO toCustomerSummaryDTO(User user, OrderStats stats) {
        CustomerSummaryResponseDTO dto = new CustomerSummaryResponseDTO();
        dto.setId(user.getId());
        dto.setFullName(user.getFullName());
        dto.setEmail(user.getEmail());
        dto.setMobile(user.getMobile());
        dto.setStatus(user.getStatus());
        if (user.getPreferredMarket() != null) {
            dto.setPreferredMarketId(user.getPreferredMarket().getId());
            dto.setPreferredMarketLabel(user.getPreferredMarket().getLabel());
        }
        dto.setTotalOrders(stats != null ? stats.totalOrders() : 0L);
        dto.setTotalSpend(stats != null ? stats.totalSpend() : BigDecimal.ZERO);
        dto.setCreatedAt(user.getCreatedAt());
        dto.setUpdatedAt(user.getUpdatedAt());
        return dto;
    }

    private String normalizePaymentPreference(String rawMethod) {
        String normalized = rawMethod.trim().toUpperCase(Locale.ROOT);
        if ("CASH ON DELIVERY".equals(normalized) || "COD".equals(normalized)) {
            return "COD";
        }
        if ("CARD".equals(normalized)) {
            return "CARD";
        }
        return "UPI";
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private record OrderStats(long totalOrders, BigDecimal totalSpend) {
    }
}
