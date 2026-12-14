package com.freshin.backend.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

import jakarta.persistence.EntityManager;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.CouponRequestDTO;
import com.freshin.backend.dto.requestDTO.CouponValidationRequestDTO;
import com.freshin.backend.dto.responseDTO.CouponResponseDTO;
import com.freshin.backend.dto.responseDTO.CouponValidationResponseDTO;
import com.freshin.backend.entity.Cart;
import com.freshin.backend.entity.CartItem;
import com.freshin.backend.entity.Coupon;
import com.freshin.backend.entity.StoreSettings;
import com.freshin.backend.repository.CartRepository;
import com.freshin.backend.repository.CouponRepository;
import com.freshin.backend.repository.CouponUsageRepository;
import com.freshin.backend.security.SecurityUtils;

@Service
public class CouponService {

    private final CouponRepository couponRepository;
    private final CouponUsageRepository couponUsageRepository;
    private final CartRepository cartRepository;
    private final StoreSettingsService storeSettingsService;
    private final SecurityUtils securityUtils;
    private final EntityManager entityManager;
    private final TransactionTemplate requiresNewReadTxTemplate;

    public CouponService(
            CouponRepository couponRepository,
            CouponUsageRepository couponUsageRepository,
            CartRepository cartRepository,
            StoreSettingsService storeSettingsService,
            SecurityUtils securityUtils,
            EntityManager entityManager,
            TransactionTemplate transactionTemplate) {
        this.couponRepository = couponRepository;
        this.couponUsageRepository = couponUsageRepository;
        this.cartRepository = cartRepository;
        this.storeSettingsService = storeSettingsService;
        this.securityUtils = securityUtils;
        this.entityManager = entityManager;
        this.requiresNewReadTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.requiresNewReadTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewReadTxTemplate.setReadOnly(true);
    }

    @Transactional(readOnly = true)
    public List<CouponResponseDTO> getAvailableCoupons() {
        LocalDateTime now = LocalDateTime.now();
        return couponRepository.findByActiveTrueAndExpiryDateAfterOrderByExpiryDateAsc(now)
                .stream()
                .filter(c -> c.getStartDate() == null || !now.isBefore(c.getStartDate()))
                .filter(c -> c.getUsedCount() < c.getUsageLimit())
                .map(this::toCouponResponseDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CouponResponseDTO> getAllCoupons() {
        return couponRepository.findAllByOrderByCreatedAtDesc()
                .stream()
                .map(this::toCouponResponseDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public CouponResponseDTO getCouponById(Long id) {
        return toCouponResponseDTO(findCouponEntityById(id));
    }

    @Transactional
    public CouponResponseDTO createCoupon(CouponRequestDTO request) {
        String normalizedCode = normalizeCode(request.getCode());
        if (couponRepository.existsByCodeIgnoreCase(normalizedCode)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Coupon code already exists: " + normalizedCode);
        }

        LocalDateTime startDate = request.getStartDate() != null ? request.getStartDate() : LocalDateTime.now();
        validateCouponRequest(request, startDate);

        Coupon coupon = new Coupon();
        applyRequest(coupon, request, normalizedCode, startDate);
        coupon.setUsedCount(0);
        return toCouponResponseDTO(couponRepository.save(coupon));
    }

    @Transactional
    public CouponResponseDTO updateCoupon(Long id, CouponRequestDTO request) {
        Coupon coupon = lockAndLoadFreshCoupon(id);

        String normalizedCode = normalizeCode(request.getCode());
        if (couponRepository.existsByCodeIgnoreCaseAndIdNot(normalizedCode, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Coupon code already exists: " + normalizedCode);
        }

        LocalDateTime startDate = request.getStartDate() != null
                ? request.getStartDate()
                : (coupon.getStartDate() != null ? coupon.getStartDate() : LocalDateTime.now());
        validateCouponRequest(request, startDate);

        applyRequest(coupon, request, normalizedCode, startDate);
        return toCouponResponseDTO(couponRepository.save(coupon));
    }

    @Transactional
    public void deleteCoupon(Long id) {
        Coupon coupon = lockAndLoadFreshCoupon(id);

        Long sameTxUsageCount = countCouponUsages(id);
        Long committedUsageCount = requiresNewReadTxTemplate.execute(status -> countCouponUsages(id));
        boolean hasUsedCount = coupon.getUsedCount() != null && coupon.getUsedCount() > 0;
        if ((sameTxUsageCount != null && sameTxUsageCount > 0)
                || (committedUsageCount != null && committedUsageCount > 0)
                || hasUsedCount) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete coupon with redemption history; deactivate it instead");
        }
        couponRepository.delete(coupon);
    }

    private Coupon lockAndLoadFreshCoupon(Long id) {
        Coupon coupon = couponRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Coupon not found"));
        // Detach any pre-existing L1 instance so re-querying FOR UPDATE hydrates fresh DB state under MySQL REPEATABLE-READ
        entityManager.detach(coupon);
        return couponRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Coupon not found"));
    }

    private Long countCouponUsages(Long couponId) {
        return entityManager.createQuery(
                        "SELECT COUNT(cu) FROM CouponUsage cu WHERE cu.coupon.id = :couponId",
                        Long.class)
                .setParameter("couponId", couponId)
                .getSingleResult();
    }

    @Transactional(readOnly = true)
    public CouponValidationResponseDTO validateCouponForCurrentCart(CouponValidationRequestDTO request) {
        Long userId = securityUtils.getCurrentUserId();
        String code = normalizeCode(request.getCode());
        Cart cart = cartRepository.findByUserIdWithItems(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cart is empty"));

        if (cart.getItems() == null || cart.getItems().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cart is empty");
        }

        BigDecimal subtotal = BigDecimal.ZERO;
        boolean hasOrganic = false;
        for (CartItem item : cart.getItems()) {
            BigDecimal itemSubtotal = item.getVendorListing().getPrice()
                    .multiply(BigDecimal.valueOf(item.getQuantity()));
            subtotal = subtotal.add(itemSubtotal);
            if (item.getVendorListing().getProduct() != null
                    && Boolean.TRUE.equals(item.getVendorListing().getProduct().getOrganic())) {
                hasOrganic = true;
            }
        }

        StoreSettings settings = storeSettingsService.getSettingsOrDefault();
        BigDecimal deliveryFee = calculateDeliveryFee(subtotal, settings);

        Coupon coupon = couponRepository.findByCodeIgnoreCase(code).orElse(null);
        CouponEvaluation evaluation = evaluateCoupon(coupon, code, userId, subtotal, deliveryFee, hasOrganic);

        CouponValidationResponseDTO response = new CouponValidationResponseDTO();
        response.setValid(evaluation.valid());
        response.setCode(code);
        if (coupon != null) {
            response.setDiscountType(coupon.getDiscountType());
            response.setDiscountValue(coupon.getDiscountValue());
        }
        response.setDiscountAmount(evaluation.discountAmount());
        response.setFinalPayable(subtotal.add(deliveryFee).subtract(evaluation.discountAmount()).max(BigDecimal.ZERO));
        response.setMessage(evaluation.message());
        return response;
    }

    public CouponEvaluation evaluateCoupon(
            Coupon coupon,
            String requestedCode,
            Long userId,
            BigDecimal subtotal,
            BigDecimal deliveryFee,
            boolean hasOrganic) {

        String code = normalizeCode(requestedCode);
        if (coupon == null) {
            return CouponEvaluation.invalid("Coupon code '" + code + "' was not found");
        }
        if (!Boolean.TRUE.equals(coupon.getActive())) {
            return CouponEvaluation.invalid("Coupon '" + coupon.getCode() + "' is not active");
        }

        LocalDateTime now = LocalDateTime.now();
        if (coupon.getStartDate() != null && now.isBefore(coupon.getStartDate())) {
            return CouponEvaluation.invalid("Coupon '" + coupon.getCode() + "' is not active yet");
        }
        if (coupon.getExpiryDate() != null && now.isAfter(coupon.getExpiryDate())) {
            return CouponEvaluation.invalid("Coupon '" + coupon.getCode() + "' has expired");
        }

        int usedCount = coupon.getUsedCount() != null ? coupon.getUsedCount() : 0;
        int usageLimit = coupon.getUsageLimit() != null ? coupon.getUsageLimit() : 0;
        if (usedCount >= usageLimit) {
            return CouponEvaluation.invalid("Coupon '" + coupon.getCode() + "' usage limit has been reached");
        }

        if (userId != null && couponUsageRepository.existsByCouponIdAndUserId(coupon.getId(), userId)) {
            return CouponEvaluation.invalid("You have already redeemed coupon '" + coupon.getCode() + "'");
        }

        if (coupon.getMinimumOrderValue() != null && subtotal.compareTo(coupon.getMinimumOrderValue()) < 0) {
            return CouponEvaluation.invalid(
                    "Minimum order value of Rs " + coupon.getMinimumOrderValue() + " is required for this coupon");
        }

        if (Boolean.TRUE.equals(coupon.getRequiresOrganic()) && !hasOrganic) {
            return CouponEvaluation.invalid("This coupon applies only when your cart includes an organic item");
        }

        BigDecimal discountAmount = computeDiscountAmount(coupon, subtotal, deliveryFee);
        if (discountAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return CouponEvaluation.invalid("This coupon does not provide a discount for the current cart");
        }

        return new CouponEvaluation(true, discountAmount, "Coupon applied successfully", coupon);
    }

    public BigDecimal calculateDeliveryFee(BigDecimal subtotal, StoreSettings settings) {
        BigDecimal threshold = settings.getFreeDeliveryThreshold() != null
                ? settings.getFreeDeliveryThreshold()
                : BigDecimal.ZERO;
        BigDecimal standardFee = settings.getStandardDeliveryFee() != null
                ? settings.getStandardDeliveryFee()
                : BigDecimal.ZERO;
        return subtotal.compareTo(threshold) >= 0 ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : standardFee;
    }

    private BigDecimal computeDiscountAmount(Coupon coupon, BigDecimal subtotal, BigDecimal deliveryFee) {
        String type = coupon.getDiscountType().trim().toUpperCase(Locale.ROOT);
        BigDecimal value = coupon.getDiscountValue();
        BigDecimal discount;

        switch (type) {
            case "PERCENT":
                discount = subtotal.multiply(value)
                        .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                if (coupon.getMaximumDiscount() != null
                        && coupon.getMaximumDiscount().compareTo(BigDecimal.ZERO) > 0
                        && discount.compareTo(coupon.getMaximumDiscount()) > 0) {
                    discount = coupon.getMaximumDiscount();
                }
                break;
            case "DELIVERY":
                discount = deliveryFee.min(value);
                break;
            case "FIXED":
            default:
                discount = value;
                if (coupon.getMaximumDiscount() != null
                        && coupon.getMaximumDiscount().compareTo(BigDecimal.ZERO) > 0
                        && discount.compareTo(coupon.getMaximumDiscount()) > 0) {
                    discount = coupon.getMaximumDiscount();
                }
                break;
        }

        BigDecimal maxPossible = subtotal.add(deliveryFee);
        if (discount.compareTo(maxPossible) > 0) {
            discount = maxPossible;
        }
        return discount.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    public Coupon findCouponEntityById(Long id) {
        return couponRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Coupon not found"));
    }

    public CouponResponseDTO toCouponResponseDTO(Coupon coupon) {
        CouponResponseDTO dto = new CouponResponseDTO();
        dto.setId(coupon.getId());
        dto.setCode(coupon.getCode());
        dto.setDiscountType(coupon.getDiscountType());
        dto.setDiscountValue(coupon.getDiscountValue());
        dto.setMinimumOrderValue(coupon.getMinimumOrderValue());
        dto.setMaximumDiscount(coupon.getMaximumDiscount());
        dto.setUsageLimit(coupon.getUsageLimit());
        dto.setUsedCount(coupon.getUsedCount());
        dto.setDescription(coupon.getDescription());
        dto.setRequiresOrganic(coupon.getRequiresOrganic());
        dto.setActive(coupon.getActive());
        dto.setStartDate(coupon.getStartDate());
        dto.setExpiryDate(coupon.getExpiryDate());
        return dto;
    }

    private void validateCouponRequest(CouponRequestDTO request, LocalDateTime startDate) {
        if (!request.getExpiryDate().isAfter(startDate)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expiry date must be after start date");
        }
        String type = request.getDiscountType().trim().toUpperCase(Locale.ROOT);
        if ("PERCENT".equals(type) && request.getDiscountValue().compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Percentage discount cannot exceed 100%");
        }
    }

    private void applyRequest(
            Coupon coupon,
            CouponRequestDTO request,
            String normalizedCode,
            LocalDateTime startDate) {
        coupon.setCode(normalizedCode);
        coupon.setDiscountType(request.getDiscountType().trim().toUpperCase(Locale.ROOT));
        coupon.setDiscountValue(request.getDiscountValue());
        coupon.setMinimumOrderValue(
                request.getMinimumOrderValue() != null ? request.getMinimumOrderValue() : BigDecimal.ZERO);
        coupon.setMaximumDiscount(request.getMaximumDiscount());
        coupon.setUsageLimit(request.getUsageLimit());
        coupon.setStartDate(startDate);
        coupon.setExpiryDate(request.getExpiryDate());
        coupon.setDescription(trimOrNull(request.getDescription()));
        coupon.setRequiresOrganic(Boolean.TRUE.equals(request.getRequiresOrganic()));
        coupon.setActive(request.getActive() != null ? request.getActive() : Boolean.TRUE);
    }

    private String normalizeCode(String code) {
        return code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
    }

    private String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public record CouponEvaluation(
            boolean valid,
            BigDecimal discountAmount,
            String message,
            Coupon coupon) {

        public static CouponEvaluation invalid(String message) {
            return new CouponEvaluation(false, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP), message, null);
        }
    }
}
