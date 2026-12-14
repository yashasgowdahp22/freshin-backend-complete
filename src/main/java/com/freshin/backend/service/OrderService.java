package com.freshin.backend.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.criteria.Predicate;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.OrderCancelRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderRequestDTO;
import com.freshin.backend.dto.requestDTO.OrderStatusUpdateRequestDTO;
import com.freshin.backend.dto.responseDTO.CartItemResponseDTO;
import com.freshin.backend.dto.responseDTO.CartResponseDTO;
import com.freshin.backend.dto.responseDTO.CheckoutPreviewResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderItemResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderResponseDTO;
import com.freshin.backend.dto.responseDTO.OrderStatusHistoryResponseDTO;
import com.freshin.backend.entity.Address;
import com.freshin.backend.entity.Cart;
import com.freshin.backend.entity.CartItem;
import com.freshin.backend.entity.Coupon;
import com.freshin.backend.entity.CouponUsage;
import com.freshin.backend.entity.DeliveryPartner;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.OrderDelivery;
import com.freshin.backend.entity.OrderItem;
import com.freshin.backend.entity.OrderStatusHistory;
import com.freshin.backend.entity.Payment;
import com.freshin.backend.entity.StoreSettings;
import com.freshin.backend.entity.User;
import com.freshin.backend.entity.VendorListing;
import com.freshin.backend.notification.OrderLifecycleNotificationEvent;
import com.freshin.backend.repository.AddressRepository;
import com.freshin.backend.repository.CartItemRepository;
import com.freshin.backend.repository.CartRepository;
import com.freshin.backend.repository.CouponRepository;
import com.freshin.backend.repository.CouponUsageRepository;
import com.freshin.backend.repository.DeliveryPartnerRepository;
import com.freshin.backend.repository.OrderDeliveryRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.OrderStatusHistoryRepository;
import com.freshin.backend.repository.PaymentRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.repository.VendorListingRepository;
import com.freshin.backend.security.SecurityUtils;

@Service
public class OrderService {

    private static final Map<String, Set<String>> ALLOWED_ADMIN_TRANSITIONS = Map.of(
            "PENDING", Set.of("CONFIRMED", "PROCESSING", "PACKED", "OUT_FOR_DELIVERY", "CANCELLED"),
            "CONFIRMED", Set.of("PROCESSING", "PACKED", "OUT_FOR_DELIVERY", "CANCELLED"),
            "PROCESSING", Set.of("PACKED", "OUT_FOR_DELIVERY", "CANCELLED"),
            "PACKED", Set.of("OUT_FOR_DELIVERY", "DELIVERED", "CANCELLED"),
            "OUT_FOR_DELIVERY", Set.of("DELIVERED", "CANCELLED"),
            "DELIVERED", Set.of(),
            "CANCELLED", Set.of()
    );

    private static final String IDEMPOTENCY_KEY_PATTERN = "^[A-Za-z0-9._:-]{1,128}$";

    private final OrderRepository orderRepository;
    private final OrderStatusHistoryRepository orderStatusHistoryRepository;
    private final OrderDeliveryRepository orderDeliveryRepository;
    private final DeliveryPartnerRepository deliveryPartnerRepository;
    private final PaymentRepository paymentRepository;
    private final VendorListingRepository vendorListingRepository;
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final AddressRepository addressRepository;
    private final CouponRepository couponRepository;
    private final CouponUsageRepository couponUsageRepository;
    private final UserRepository userRepository;
    private final StoreSettingsService storeSettingsService;
    private final CouponService couponService;
    private final InventoryService inventoryService;
    private final CartService cartService;
    private final SecurityUtils securityUtils;
    private final TransactionTemplate writeTxTemplate;
    private final TransactionTemplate readOnlyTxTemplate;
    private final TransactionTemplate requiresNewReadTxTemplate;
    private ApplicationEventPublisher applicationEventPublisher;

    @Autowired(required = false)
    public void setApplicationEventPublisher(ApplicationEventPublisher applicationEventPublisher) {
        this.applicationEventPublisher = applicationEventPublisher;
    }

    public OrderService(
            OrderRepository orderRepository,
            OrderStatusHistoryRepository orderStatusHistoryRepository,
            OrderDeliveryRepository orderDeliveryRepository,
            DeliveryPartnerRepository deliveryPartnerRepository,
            PaymentRepository paymentRepository,
            VendorListingRepository vendorListingRepository,
            CartRepository cartRepository,
            CartItemRepository cartItemRepository,
            AddressRepository addressRepository,
            CouponRepository couponRepository,
            CouponUsageRepository couponUsageRepository,
            UserRepository userRepository,
            StoreSettingsService storeSettingsService,
            CouponService couponService,
            InventoryService inventoryService,
            CartService cartService,
            SecurityUtils securityUtils,
            TransactionTemplate transactionTemplate) {
        this.orderRepository = orderRepository;
        this.orderStatusHistoryRepository = orderStatusHistoryRepository;
        this.orderDeliveryRepository = orderDeliveryRepository;
        this.deliveryPartnerRepository = deliveryPartnerRepository;
        this.paymentRepository = paymentRepository;
        this.vendorListingRepository = vendorListingRepository;
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.addressRepository = addressRepository;
        this.couponRepository = couponRepository;
        this.couponUsageRepository = couponUsageRepository;
        this.userRepository = userRepository;
        this.storeSettingsService = storeSettingsService;
        this.couponService = couponService;
        this.inventoryService = inventoryService;
        this.cartService = cartService;
        this.securityUtils = securityUtils;
        this.writeTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.writeTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.writeTxTemplate.setReadOnly(false);

        this.readOnlyTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.readOnlyTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.readOnlyTxTemplate.setReadOnly(true);

        this.requiresNewReadTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.requiresNewReadTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewReadTxTemplate.setReadOnly(true);
    }

    @Transactional(readOnly = true)
    public CheckoutPreviewResponseDTO previewCheckout(String couponCode) {
        Long userId = securityUtils.getCurrentUserId();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        Cart cart = cartRepository.findByUserIdWithItems(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cart is empty"));
        if (cart.getItems() == null || cart.getItems().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cart is empty");
        }

        CartResponseDTO cartDTO = cartService.toCartResponseDTO(cart, user.getPreferredMarket());
        BigDecimal subtotal = cartDTO.getSubtotal();
        boolean hasOrganic = cartDTO.getItems().stream()
                .anyMatch(item -> Boolean.TRUE.equals(item.getOrganic()));

        StoreSettings settings = storeSettingsService.getSettingsOrDefault();
        BigDecimal deliveryFee = couponService.calculateDeliveryFee(subtotal, settings);

        BigDecimal discountAmount = BigDecimal.ZERO;
        Boolean couponValid = null;
        String couponMessage = null;
        String normalizedCode = null;

        if (couponCode != null && !couponCode.trim().isEmpty()) {
            normalizedCode = couponCode.trim().toUpperCase(Locale.ROOT);
            Coupon coupon = couponRepository.findByCodeIgnoreCase(normalizedCode).orElse(null);
            CouponService.CouponEvaluation eval = couponService.evaluateCoupon(
                    coupon, normalizedCode, userId, subtotal, deliveryFee, hasOrganic);
            couponValid = eval.valid();
            couponMessage = eval.message();
            discountAmount = eval.discountAmount();
        }

        CheckoutPreviewResponseDTO preview = new CheckoutPreviewResponseDTO();
        preview.setMarketId(cartDTO.getMarketId());
        preview.setMarketCode(cartDTO.getMarketCode());
        preview.setMarketName(cartDTO.getMarketName());
        preview.setItems(cartDTO.getItems());
        preview.setTotalQuantity(cartDTO.getTotalItems());
        preview.setSubtotal(subtotal);
        preview.setDeliveryFee(deliveryFee);
        preview.setFreeDeliveryThreshold(settings.getFreeDeliveryThreshold());
        preview.setDiscountAmount(discountAmount);
        preview.setTotalAmount(subtotal.add(deliveryFee).subtract(discountAmount).max(BigDecimal.ZERO));
        preview.setCouponCode(normalizedCode);
        preview.setCouponValid(couponValid);
        preview.setCouponMessage(couponMessage);
        return preview;
    }

    /**
     * Backward-compatible checkout entry point preserving legacy key-less behaviour.
     */
    public OrderResponseDTO placeOrder(OrderRequestDTO request) {
        return placeOrderWithIdempotency(request, null).order();
    }

    /**
     * Places an order idempotently when an optional {@code Idempotency-Key} is supplied.
     */
    public CheckoutPlacementResult placeOrderWithIdempotency(OrderRequestDTO request, String rawIdempotencyKey) {
        String normalizedKey = normalizeAndValidateIdempotencyKey(rawIdempotencyKey);
        Long userId = securityUtils.getCurrentUserId();
        String requestHash = normalizedKey != null ? computeRequestHash(request) : null;

        if (normalizedKey != null) {
            CheckoutPlacementResult fastPath = readOnlyTxTemplate.execute(
                    status -> findExistingIdempotentOrder(userId, normalizedKey, requestHash));
            if (fastPath != null) {
                return fastPath;
            }
        }

        try {
            return writeTxTemplate.execute(
                    status -> executeCheckoutInWriteTx(userId, request, normalizedKey, requestHash));
        } catch (DataIntegrityViolationException ex) {
            if (normalizedKey != null && isIdempotencyConstraintViolation(ex)) {
                CheckoutPlacementResult recovered = requiresNewReadTxTemplate.execute(
                        status -> findExistingIdempotentOrder(userId, normalizedKey, requestHash));
                if (recovered != null) {
                    return recovered;
                }
            }
            throw ex;
        }
    }

    private CheckoutPlacementResult executeCheckoutInWriteTx(
            Long userId,
            OrderRequestDTO request,
            String normalizedKey,
            String requestHash) {
        // Acquire Cart lock first so concurrent checkouts for the same customer serialize cleanly
        Optional<Cart> lockedCartOpt = cartRepository.findByUserIdForUpdate(userId);
        if (normalizedKey != null) {
            // REQUIRES_NEW ensures visibility of orders committed while waiting for the Cart lock under MySQL REPEATABLE READ
            CheckoutPlacementResult postLockMatch = requiresNewReadTxTemplate.execute(
                    status -> findExistingIdempotentOrder(userId, normalizedKey, requestHash));
            if (postLockMatch != null) {
                return postLockMatch;
            }
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        Address address = addressRepository.findByIdAndUserId(request.getAddressId(), userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Selected delivery address was not found"));

        Cart cart = lockedCartOpt
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Your cart is empty"));
        List<CartItem> lockedCartItems = cartItemRepository.findByCartIdForUpdate(cart.getId());
        if (lockedCartItems.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Your cart is empty");
        }

        List<Long> sortedListingIds = lockedCartItems.stream()
                .map(ci -> ci.getVendorListing().getId())
                .distinct()
                .sorted()
                .toList();

        List<VendorListing> lockedListings = vendorListingRepository.findAllByIdInForUpdate(sortedListingIds);
        Map<Long, VendorListing> listingMap = new LinkedHashMap<>();
        for (VendorListing listing : lockedListings) {
            listingMap.put(listing.getId(), listing);
        }

        Market orderMarket = null;
        BigDecimal subtotal = BigDecimal.ZERO;
        boolean hasOrganic = false;
        List<OrderItem> orderItems = new ArrayList<>();

        for (CartItem cartItem : lockedCartItems) {
            VendorListing listing = listingMap.get(cartItem.getVendorListing().getId());
            if (listing == null || !Boolean.TRUE.equals(listing.getAvailable())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "One or more items in your cart are no longer available");
            }
            if (listing.getProduct() == null || !Boolean.TRUE.equals(listing.getProduct().getActive())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Product is no longer active");
            }
            if (listing.getMarket() == null || !Boolean.TRUE.equals(listing.getMarket().getActive())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Selected market is not active");
            }
            if (orderMarket == null) {
                orderMarket = listing.getMarket();
            } else if (!orderMarket.getId().equals(listing.getMarket().getId())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Cart items must belong to a single market");
            }

            int availableStock = listing.getStockQuantity() != null ? listing.getStockQuantity() : 0;
            int requestedQty = cartItem.getQuantity();
            if (requestedQty <= 0 || availableStock < requestedQty) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Insufficient stock for " + listing.getProduct().getName()
                                + " (available: " + availableStock + ")");
            }

            BigDecimal unitPrice = listing.getPrice();
            BigDecimal lineSubtotal = unitPrice.multiply(BigDecimal.valueOf(requestedQty));
            subtotal = subtotal.add(lineSubtotal);
            if (Boolean.TRUE.equals(listing.getProduct().getOrganic())) {
                hasOrganic = true;
            }

            OrderItem orderItem = new OrderItem();
            orderItem.setVendorListing(listing);
            orderItem.setProductName(listing.getProduct().getName());
            orderItem.setSupplierName(listing.getSupplier() != null ? listing.getSupplier().getName() : null);
            orderItem.setImageUrl(listing.getProduct().getImageUrl());
            orderItem.setUnit(listing.getUnit());
            orderItem.setQuantity(requestedQty);
            orderItem.setUnitPrice(unitPrice);
            orderItem.setSubtotal(lineSubtotal);
            orderItems.add(orderItem);
        }

        StoreSettings settings = storeSettingsService.getSettingsOrDefault();
        BigDecimal deliveryFee = couponService.calculateDeliveryFee(subtotal, settings);

        Coupon appliedCoupon = null;
        BigDecimal discountAmount = BigDecimal.ZERO;
        if (request.getCouponCode() != null && !request.getCouponCode().trim().isEmpty()) {
            String normalizedCode = request.getCouponCode().trim().toUpperCase(Locale.ROOT);
            Coupon lockedCoupon = couponRepository.findByCodeIgnoreCaseForUpdate(normalizedCode)
                    .orElse(null);
            CouponService.CouponEvaluation eval = couponService.evaluateCoupon(
                    lockedCoupon, normalizedCode, userId, subtotal, deliveryFee, hasOrganic);
            if (!eval.valid()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, eval.message());
            }
            appliedCoupon = eval.coupon();
            discountAmount = eval.discountAmount();
        }

        BigDecimal totalAmount = subtotal.add(deliveryFee).subtract(discountAmount).max(BigDecimal.ZERO);
        String paymentMethod = PaymentService.normalizePaymentMethod(request.getPaymentMethod());
        String initialPaymentStatus = "COD".equals(paymentMethod) ? "COD_PENDING" : "PENDING";

        Order order = new Order();
        order.setOrderNumber(generateOrderNumber());
        order.setIdempotencyKey(normalizedKey);
        order.setRequestHash(requestHash);
        order.setUser(user);
        order.setMarket(orderMarket);
        order.setDeliveryAddress(address);
        order.setDeliveryFullName(address.getFullName());
        order.setDeliveryMobileNumber(address.getMobileNumber());
        order.setDeliveryHouseNo(address.getHouseNo());
        order.setDeliveryStreetArea(address.getStreetArea());
        order.setDeliveryCity(address.getCity());
        order.setDeliveryState(address.getState());
        order.setDeliveryPinCode(address.getPinCode());
        order.setDeliveryInstructions(address.getInstructions());
        order.setSubtotal(subtotal);
        order.setDeliveryFee(deliveryFee);
        order.setDiscountAmount(discountAmount);
        order.setTotalAmount(totalAmount);
        order.setCouponCode(appliedCoupon != null ? appliedCoupon.getCode() : null);
        order.setStatus("PENDING");
        order.setPaymentMethod(paymentMethod);
        order.setPaymentStatus(initialPaymentStatus);
        order.setEstimatedDelivery(computeEstimatedDeliveryWindow(settings.getSameDayCutoffHour()));

        for (OrderItem item : orderItems) {
            item.setOrder(order);
            order.getItems().add(item);
        }

        Order savedOrder = orderRepository.save(order);

        for (OrderItem item : savedOrder.getItems()) {
            VendorListing listing = listingMap.get(item.getVendorListing().getId());
            int previousStock = listing.getStockQuantity();
            int newStock = previousStock - item.getQuantity();
            listing.setStockQuantity(newStock);
            vendorListingRepository.save(listing);

            inventoryService.recordMovement(
                    listing,
                    previousStock,
                    -item.getQuantity(),
                    newStock,
                    "ORDER_DEDUCTION",
                    "Order " + savedOrder.getOrderNumber(),
                    user
            );
        }

        if (appliedCoupon != null) {
            appliedCoupon.setUsedCount(appliedCoupon.getUsedCount() + 1);
            couponRepository.save(appliedCoupon);

            CouponUsage usage = new CouponUsage();
            usage.setCoupon(appliedCoupon);
            usage.setUser(user);
            usage.setOrder(savedOrder);
            usage.setDiscountAmount(discountAmount);
            couponUsageRepository.save(usage);
        }

        OrderStatusHistory initialHistory = new OrderStatusHistory();
        initialHistory.setOrder(savedOrder);
        initialHistory.setPreviousStatus(null);
        initialHistory.setNewStatus("PENDING");
        initialHistory.setChangedBy(user);
        initialHistory.setDescription("Order placed by customer");
        orderStatusHistoryRepository.save(initialHistory);

        OrderDelivery delivery = new OrderDelivery();
        delivery.setOrder(savedOrder);
        delivery.setStatus("UNASSIGNED");
        orderDeliveryRepository.save(delivery);

        if ("COD".equals(paymentMethod)) {
            Payment codPayment = new Payment();
            codPayment.setOrder(savedOrder);
            codPayment.setAmount(totalAmount);
            codPayment.setPaymentMethod("COD");
            codPayment.setStatus("COD_PENDING");
            codPayment.setGatewayName("OFFLINE_COD");
            paymentRepository.save(codPayment);
        }

        cart.getItems().clear();
        cartItemRepository.deleteByCartId(cart.getId());

        publishNotification(OrderLifecycleNotificationEvent.orderPlaced(savedOrder));

        OrderResponseDTO createdDto =
                toOrderResponseDTO(orderRepository.findByIdWithDetails(savedOrder.getId()).orElse(savedOrder));
        return new CheckoutPlacementResult(createdDto, false);
    }

    private CheckoutPlacementResult findExistingIdempotentOrder(
            Long userId,
            String normalizedKey,
            String requestHash) {
        Optional<Order> existingOpt = orderRepository.findByUserIdAndIdempotencyKeyWithDetails(userId, normalizedKey);
        if (existingOpt.isEmpty()) {
            return null;
        }
        Order existing = existingOpt.get();
        if (existing.getRequestHash() == null || !MessageDigest.isEqual(
                existing.getRequestHash().getBytes(StandardCharsets.UTF_8),
                requestHash.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Idempotency-Key has already been used with a different checkout request");
        }
        return new CheckoutPlacementResult(toOrderResponseDTO(existing), true);
    }

    private String normalizeAndValidateIdempotencyKey(String rawKey) {
        if (rawKey == null) {
            return null;
        }
        if (!rawKey.matches(IDEMPOTENCY_KEY_PATTERN)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Idempotency-Key header must be 1 to 128 characters matching [A-Za-z0-9._:-]");
        }
        return rawKey.toLowerCase(Locale.ROOT);
    }

    private String computeRequestHash(OrderRequestDTO request) {
        String addressPart = request.getAddressId() != null ? String.valueOf(request.getAddressId()) : "";
        String couponPart = (request.getCouponCode() == null || request.getCouponCode().trim().isEmpty())
                ? ""
                : request.getCouponCode().trim().toUpperCase(Locale.ROOT);
        String couponPresence = couponPart.isEmpty() ? "0" : "1";
        String paymentPart = request.getPaymentMethod() != null
                ? PaymentService.normalizePaymentMethod(request.getPaymentMethod())
                : "";

        String canonical = "v1|"
                + "addressId=" + addressPart.length() + ":" + addressPart + "|"
                + "hasCoupon=" + couponPresence + "|"
                + "couponCode=" + couponPart.length() + ":" + couponPart + "|"
                + "paymentMethod=" + paymentPart.length() + ":" + paymentPart;
        return sha256Hex(canonical);
    }

    private String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable", ex);
        }
    }

    private boolean isIdempotencyConstraintViolation(DataIntegrityViolationException ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof ConstraintViolationException cve) {
                String constraintName = cve.getConstraintName();
                if (constraintName != null && !constraintName.isBlank()) {
                    return constraintName.toUpperCase(Locale.ROOT).contains("UK_ORDER_USER_IDEMPOTENCY");
                }
            }
            if (cursor instanceof SQLException sqlEx) {
                String msg = sqlEx.getMessage() != null ? sqlEx.getMessage().toUpperCase(Locale.ROOT) : "";
                if (msg.contains("UK_ORDER_USER_IDEMPOTENCY")) {
                    return true;
                }
                String sqlState = sqlEx.getSQLState();
                if (("23505".equals(sqlState) || ("23000".equals(sqlState) && sqlEx.getErrorCode() == 1062))
                        && (msg.contains("IDEMPOTENCY_KEY") || !msg.contains("UK_"))) {
                    return true;
                }
            }
            cursor = cursor.getCause();
        }
        String topMsg = ex.getMessage() != null ? ex.getMessage().toUpperCase(Locale.ROOT) : "";
        return topMsg.contains("UK_ORDER_USER_IDEMPOTENCY");
    }

    /**
     * Outcome of an idempotent checkout call distinguishing new creation from replay.
     */
    public record CheckoutPlacementResult(OrderResponseDTO order, boolean replayed) {
    }

    @Transactional(readOnly = true)
    public List<OrderResponseDTO> getMyOrders() {
        Long userId = securityUtils.getCurrentUserId();
        return toOrderResponseDTOs(orderRepository.findByUserIdWithDetails(userId));
    }

    @Transactional(readOnly = true)
    public OrderResponseDTO getMyOrderById(Long orderId) {
        Long userId = securityUtils.getCurrentUserId();
        Order order = orderRepository.findByIdAndUserIdWithDetails(orderId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        return toOrderResponseDTO(order);
    }

    @Transactional
    public OrderResponseDTO cancelMyOrder(Long orderId, OrderCancelRequestDTO request) {
        Long userId = securityUtils.getCurrentUserId();
        // Keep OrderItem.vendorListing unloaded until applyCancellation locks listings FOR UPDATE
        Order order = orderRepository.findByIdAndUserIdForUpdate(orderId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        if (!"PENDING".equalsIgnoreCase(order.getStatus())
                && !"CONFIRMED".equalsIgnoreCase(order.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Order cannot be cancelled once it reaches " + order.getStatus());
        }

        String reason = (request != null && request.getReason() != null && !request.getReason().isBlank())
                ? request.getReason().trim()
                : "Cancelled by customer";

        applyCancellation(order, order.getUser(), reason);
        return toOrderResponseDTO(orderRepository.findByIdWithDetails(orderId).orElse(order));
    }

    @Transactional(readOnly = true)
    public List<OrderResponseDTO> getAdminOrders(String status, Long marketId, String search) {
        Specification<Order> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status.trim())) {
                predicates.add(cb.equal(cb.upper(root.get("status")), status.trim().toUpperCase(Locale.ROOT)));
            }
            if (marketId != null) {
                predicates.add(cb.equal(root.get("market").get("id"), marketId));
            }
            if (search != null && !search.isBlank()) {
                String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("orderNumber")), pattern),
                        cb.like(cb.lower(root.get("deliveryFullName")), pattern),
                        cb.like(cb.lower(root.get("deliveryMobileNumber")), pattern)
                ));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        List<Order> matching = orderRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdAt"));
        if (matching.isEmpty()) {
            return List.of();
        }

        List<Long> matchingIds = matching.stream()
                .map(Order::getId)
                .toList();
        Map<Long, Order> detailedById = new LinkedHashMap<>(matchingIds.size());
        for (Order detailed : orderRepository.findWithDetailsByIdInOrderByCreatedAtDesc(matchingIds)) {
            detailedById.put(detailed.getId(), detailed);
        }
        List<Order> detailedOrders = matching.stream()
                .map(order -> detailedById.getOrDefault(order.getId(), order))
                .toList();
        return toOrderResponseDTOs(detailedOrders);
    }

    @Transactional(readOnly = true)
    public OrderResponseDTO getAdminOrderById(Long orderId) {
        Order order = orderRepository.findByIdWithDetails(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        return toOrderResponseDTO(order);
    }

    @Transactional
    public OrderResponseDTO updateOrderStatus(Long orderId, OrderStatusUpdateRequestDTO request) {
        // Keep OrderItem.vendorListing unloaded until applyCancellation locks listings FOR UPDATE
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        String currentStatus = order.getStatus().toUpperCase(Locale.ROOT);
        String targetStatus = request.getStatus().trim().toUpperCase(Locale.ROOT);
        if (currentStatus.equals(targetStatus)) {
            return toOrderResponseDTO(orderRepository.findByIdWithDetails(orderId).orElse(order));
        }

        Set<String> allowed = ALLOWED_ADMIN_TRANSITIONS.getOrDefault(currentStatus, Set.of());
        if (!allowed.contains(targetStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid status transition from " + currentStatus + " to " + targetStatus);
        }

        User admin = inventoryService.resolveAuthenticatedUserOrNull();
        String description = (request.getDescription() != null && !request.getDescription().isBlank())
                ? request.getDescription().trim()
                : "Order status updated to " + targetStatus;

        if ("CANCELLED".equals(targetStatus)) {
            applyCancellation(order, admin, description);
        } else {
            order.setStatus(targetStatus);
            if ("DELIVERED".equals(targetStatus)) {
                markDeliveredSettlement(order);
            }
            orderRepository.save(order);
            appendHistory(order, currentStatus, targetStatus, admin, description);
            syncDeliveryForStatusChange(order, targetStatus);
            if ("OUT_FOR_DELIVERY".equals(targetStatus)) {
                publishNotification(OrderLifecycleNotificationEvent.orderDispatched(order));
            } else if ("DELIVERED".equals(targetStatus)) {
                publishNotification(OrderLifecycleNotificationEvent.orderDelivered(order));
            }
        }

        return toOrderResponseDTO(orderRepository.findByIdWithDetails(orderId).orElse(order));
    }

    /**
     * Maps multiple orders cleanly using two batch queries for deliveries and status history (no N+1).
     */
    public List<OrderResponseDTO> toOrderResponseDTOs(List<Order> orders) {
        if (orders == null || orders.isEmpty()) {
            return List.of();
        }
        List<Long> orderIds = orders.stream().map(Order::getId).toList();
        Map<Long, OrderDelivery> deliveryByOrderId = new LinkedHashMap<>();
        for (OrderDelivery delivery : orderDeliveryRepository.findByOrderIdInWithDetails(orderIds)) {
            if (delivery.getOrder() != null) {
                deliveryByOrderId.put(delivery.getOrder().getId(), delivery);
            }
        }
        Map<Long, List<OrderStatusHistory>> historyByOrderId = new LinkedHashMap<>();
        for (OrderStatusHistory history : orderStatusHistoryRepository.findByOrderIdInOrderByChangedAtAsc(orderIds)) {
            if (history.getOrder() != null) {
                historyByOrderId
                        .computeIfAbsent(history.getOrder().getId(), ignored -> new ArrayList<>())
                        .add(history);
            }
        }
        return orders.stream()
                .map(order -> toOrderResponseDTO(
                        order,
                        deliveryByOrderId.get(order.getId()),
                        historyByOrderId.getOrDefault(order.getId(), List.of())))
                .toList();
    }

    public OrderResponseDTO toOrderResponseDTO(Order order) {
        OrderDelivery delivery = orderDeliveryRepository.findByOrderId(order.getId()).orElse(null);
        List<OrderStatusHistory> historyList =
                orderStatusHistoryRepository.findByOrderIdOrderByChangedAtAsc(order.getId());
        return toOrderResponseDTO(order, delivery, historyList);
    }

    private OrderResponseDTO toOrderResponseDTO(
            Order order,
            OrderDelivery delivery,
            List<OrderStatusHistory> historyList) {
        OrderResponseDTO dto = new OrderResponseDTO();
        dto.setId(order.getId());
        dto.setOrderNumber(order.getOrderNumber());
        if (order.getUser() != null) {
            dto.setUserId(order.getUser().getId());
            dto.setCustomerName(order.getUser().getFullName());
            dto.setCustomerMobile(order.getUser().getMobile());
        }
        if (order.getMarket() != null) {
            dto.setMarketId(order.getMarket().getId());
            dto.setMarketCode(order.getMarket().getCode());
            dto.setMarketName(order.getMarket().getLabel());
        }
        dto.setSubtotal(order.getSubtotal());
        dto.setDeliveryFee(order.getDeliveryFee());
        dto.setDiscountAmount(order.getDiscountAmount());
        dto.setTotalAmount(order.getTotalAmount());
        dto.setCouponCode(order.getCouponCode());
        dto.setStatus(order.getStatus());
        dto.setPaymentMethod(order.getPaymentMethod());
        dto.setPaymentStatus(order.getPaymentStatus());
        dto.setEstimatedDelivery(order.getEstimatedDelivery());
        dto.setDeliveryFullName(order.getDeliveryFullName());
        dto.setDeliveryMobileNumber(order.getDeliveryMobileNumber());
        dto.setDeliveryHouseNo(order.getDeliveryHouseNo());
        dto.setDeliveryStreetArea(order.getDeliveryStreetArea());
        dto.setDeliveryCity(order.getDeliveryCity());
        dto.setDeliveryState(order.getDeliveryState());
        dto.setDeliveryPinCode(order.getDeliveryPinCode());
        dto.setDeliveryInstructions(order.getDeliveryInstructions());
        dto.setCreatedAt(order.getCreatedAt());
        dto.setUpdatedAt(order.getUpdatedAt());

        List<OrderItemResponseDTO> itemDTOs = order.getItems().stream()
                .map(this::toOrderItemResponseDTO)
                .toList();
        dto.setItems(itemDTOs);

        if (delivery != null) {
            dto.setDelivery(OrderDeliveryService.toOrderDeliveryResponseDTO(delivery));
        }

        List<OrderStatusHistoryResponseDTO> historyDTOs = historyList.stream()
                .map(this::toHistoryResponseDTO)
                .toList();
        dto.setStatusHistory(historyDTOs);

        return dto;
    }

    private void applyCancellation(Order order, User actor, String reason) {
        String previousStatus = order.getStatus();

        List<Long> listingIds = order.getItems().stream()
                .filter(oi -> oi.getVendorListing() != null)
                .map(oi -> oi.getVendorListing().getId())
                .distinct()
                .sorted()
                .toList();

        if (!listingIds.isEmpty()) {
            List<VendorListing> lockedListings = vendorListingRepository.findAllByIdInForUpdate(listingIds);
            Map<Long, VendorListing> listingMap = new LinkedHashMap<>();
            for (VendorListing listing : lockedListings) {
                listingMap.put(listing.getId(), listing);
            }

            for (OrderItem item : order.getItems()) {
                if (item.getVendorListing() == null) {
                    continue;
                }
                VendorListing listing = listingMap.get(item.getVendorListing().getId());
                if (listing != null) {
                    int prevStock = listing.getStockQuantity() != null ? listing.getStockQuantity() : 0;
                    int restoredStock = prevStock + item.getQuantity();
                    listing.setStockQuantity(restoredStock);
                    vendorListingRepository.save(listing);

                    inventoryService.recordMovement(
                            listing,
                            prevStock,
                            item.getQuantity(),
                            restoredStock,
                            "ORDER_RESTORE",
                            "Cancelled order " + order.getOrderNumber() + ": " + reason,
                            actor
                    );
                }
            }
        }

        couponUsageRepository.findByOrderId(order.getId()).ifPresent(usage -> {
            Long couponId = usage.getCoupon() != null ? usage.getCoupon().getId() : null;
            Coupon coupon = couponId == null
                    ? null
                    : couponRepository.findByIdForUpdate(couponId).orElse(null);
            if (coupon == null) {
                throw new ResponseStatusException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "Coupon not found for order usage");
            }
            if (coupon.getUsedCount() != null && coupon.getUsedCount() > 0) {
                coupon.setUsedCount(coupon.getUsedCount() - 1);
                couponRepository.save(coupon);
            }
            couponUsageRepository.delete(usage);
        });

        order.setStatus("CANCELLED");
        if ("PAID".equalsIgnoreCase(order.getPaymentStatus())) {
            order.setPaymentStatus("REFUND_PENDING");
        } else if (!"FAILED".equalsIgnoreCase(order.getPaymentStatus())) {
            order.setPaymentStatus("CANCELLED");
        }
        orderRepository.save(order);

        appendHistory(order, previousStatus, "CANCELLED", actor, reason);
        syncDeliveryForStatusChange(order, "CANCELLED");
        publishNotification(OrderLifecycleNotificationEvent.orderCancelled(order));
    }

    private void publishNotification(OrderLifecycleNotificationEvent event) {
        if (applicationEventPublisher != null && event != null) {
            applicationEventPublisher.publishEvent(event);
        }
    }

    private void markDeliveredSettlement(Order order) {
        if ("COD".equalsIgnoreCase(order.getPaymentMethod())) {
            order.setPaymentStatus("PAID");
            paymentRepository.findTopByOrderIdOrderByCreatedAtDesc(order.getId())
                    .ifPresent(payment -> {
                        payment.setStatus("PAID");
                        paymentRepository.save(payment);
                    });
        }
    }

    private void syncDeliveryForStatusChange(Order order, String newOrderStatus) {
        orderDeliveryRepository.findByOrderId(order.getId()).ifPresent(delivery -> {
            if ("OUT_FOR_DELIVERY".equals(newOrderStatus)) {
                delivery.setStatus("IN_TRANSIT");
                if (delivery.getPickedUpAt() == null) {
                    delivery.setPickedUpAt(LocalDateTime.now());
                }
                orderDeliveryRepository.save(delivery);
            } else if ("PACKED".equals(newOrderStatus) && "UNASSIGNED".equalsIgnoreCase(delivery.getStatus())) {
                delivery.setStatus("READY_FOR_PICKUP");
                orderDeliveryRepository.save(delivery);
            } else if ("DELIVERED".equals(newOrderStatus)) {
                delivery.setStatus("DELIVERED");
                if (delivery.getPickedUpAt() == null) {
                    delivery.setPickedUpAt(LocalDateTime.now());
                }
                if (delivery.getDeliveredAt() == null) {
                    delivery.setDeliveredAt(LocalDateTime.now());
                }
                orderDeliveryRepository.save(delivery);
                freePartnerIfNoActiveDeliveries(delivery);
            } else if ("CANCELLED".equals(newOrderStatus)) {
                delivery.setStatus("CANCELLED");
                orderDeliveryRepository.save(delivery);
                freePartnerIfNoActiveDeliveries(delivery);
            }
        });
    }

    private void freePartnerIfNoActiveDeliveries(OrderDelivery finishedDelivery) {
        DeliveryPartner partner = finishedDelivery.getDeliveryPartner();
        if (partner == null || !"BUSY".equalsIgnoreCase(partner.getStatus())) {
            return;
        }
        Set<String> activeStatuses = Set.of("ASSIGNED", "SORTING_AT_HUB", "READY_FOR_PICKUP", "IN_TRANSIT");
        boolean stillBusy = orderDeliveryRepository.findAllWithDetailsOrderByOrderCreatedAtDesc()
                .stream()
                .filter(d -> !d.getId().equals(finishedDelivery.getId()))
                .filter(d -> d.getDeliveryPartner() != null && d.getDeliveryPartner().getId().equals(partner.getId()))
                .anyMatch(d -> activeStatuses.contains(d.getStatus()));
        if (!stillBusy) {
            partner.setStatus("AVAILABLE");
            deliveryPartnerRepository.save(partner);
        }
    }

    private void appendHistory(
            Order order,
            String previousStatus,
            String newStatus,
            User changedBy,
            String description) {
        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrder(order);
        history.setPreviousStatus(previousStatus);
        history.setNewStatus(newStatus);
        history.setChangedBy(changedBy);
        history.setDescription(description);
        orderStatusHistoryRepository.save(history);
    }

    private OrderItemResponseDTO toOrderItemResponseDTO(OrderItem item) {
        OrderItemResponseDTO dto = new OrderItemResponseDTO();
        dto.setId(item.getId());
        if (item.getVendorListing() != null) {
            dto.setVendorListingId(item.getVendorListing().getId());
            if (item.getVendorListing().getProduct() != null) {
                dto.setProductId(item.getVendorListing().getProduct().getId());
            }
        }
        dto.setProductName(item.getProductName());
        dto.setSupplierName(item.getSupplierName());
        dto.setImageUrl(item.getImageUrl());
        dto.setUnit(item.getUnit());
        dto.setQuantity(item.getQuantity());
        dto.setUnitPrice(item.getUnitPrice());
        dto.setSubtotal(item.getSubtotal());
        return dto;
    }

    private OrderStatusHistoryResponseDTO toHistoryResponseDTO(OrderStatusHistory history) {
        OrderStatusHistoryResponseDTO dto = new OrderStatusHistoryResponseDTO();
        dto.setId(history.getId());
        dto.setPreviousStatus(history.getPreviousStatus());
        dto.setNewStatus(history.getNewStatus());
        if (history.getChangedBy() != null) {
            dto.setChangedByName(history.getChangedBy().getFullName());
        }
        dto.setDescription(history.getDescription());
        dto.setChangedAt(history.getChangedAt());
        return dto;
    }

    private String generateOrderNumber() {
        String datePart = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        String randomPart = UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase(Locale.ROOT);
        return "ORD-" + datePart + "-" + randomPart;
    }

    private String computeEstimatedDeliveryWindow(Integer cutoffHour) {
        int cutoff = cutoffHour != null ? cutoffHour : 14;
        if (LocalTime.now().getHour() < cutoff) {
            return "Same Day Delivery (6:00 PM - 8:00 PM)";
        }
        return "Next Day Morning (7:00 AM - 9:00 AM)";
    }
}
