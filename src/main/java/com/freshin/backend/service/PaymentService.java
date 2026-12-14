package com.freshin.backend.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.PaymentRequestDTO;
import com.freshin.backend.dto.requestDTO.PaymentVerificationRequestDTO;
import com.freshin.backend.dto.responseDTO.PaymentAttemptResponseDTO;
import com.freshin.backend.dto.responseDTO.PaymentResponseDTO;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.OrderStatusHistory;
import com.freshin.backend.entity.Payment;
import com.freshin.backend.entity.PaymentAttempt;
import com.freshin.backend.entity.User;
import com.freshin.backend.exception.PaymentProcessingException;
import com.freshin.backend.notification.OrderLifecycleNotificationEvent;
import com.freshin.backend.payment.gateway.CashfreePaymentGatewayClient;
import com.freshin.backend.payment.gateway.PaymentGatewayClient;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayCreateOrderRequest;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayOrderSession;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayOrderStatus;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayPaymentAttemptData;
import com.freshin.backend.payment.gateway.PaymentGatewayProperties;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.OrderStatusHistoryRepository;
import com.freshin.backend.repository.PaymentAttemptRepository;
import com.freshin.backend.repository.PaymentRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.security.SecurityUtils;

/**
 * Payment orchestration service supporting COD and provider-neutral gateway sessions, retries, and reconciliation.
 */
@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final OrderStatusHistoryRepository orderStatusHistoryRepository;
    private final PaymentAttemptRepository paymentAttemptRepository;
    private final Map<String, PaymentGatewayClient> gatewayClients;
    private final PaymentGatewayProperties gatewayProperties;
    private final SecurityUtils securityUtils;
    private final TransactionTemplate transactionTemplate;
    private ApplicationEventPublisher applicationEventPublisher;
    private UserRepository userRepository;

    @Autowired(required = false)
    public void setApplicationEventPublisher(ApplicationEventPublisher applicationEventPublisher) {
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Autowired(required = false)
    public void setUserRepository(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public PaymentService(
            PaymentRepository paymentRepository,
            OrderRepository orderRepository,
            OrderStatusHistoryRepository orderStatusHistoryRepository,
            SecurityUtils securityUtils,
            String gatewayProvider,
            String gatewayKeyId,
            String gatewayKeySecret) {
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
        this.orderStatusHistoryRepository = orderStatusHistoryRepository;
        this.paymentAttemptRepository = null;
        this.gatewayClients = Map.of();
        this.gatewayProperties = new PaymentGatewayProperties();
        this.gatewayProperties.setGatewayProvider(gatewayProvider != null ? gatewayProvider.trim() : "");
        this.gatewayProperties.setGatewayKeyId(gatewayKeyId != null ? gatewayKeyId.trim() : "");
        this.gatewayProperties.setGatewayKeySecret(gatewayKeySecret != null ? gatewayKeySecret.trim() : "");
        this.securityUtils = securityUtils;
        this.transactionTemplate = null;
    }

    @Autowired
    public PaymentService(
            PaymentRepository paymentRepository,
            OrderRepository orderRepository,
            OrderStatusHistoryRepository orderStatusHistoryRepository,
            PaymentAttemptRepository paymentAttemptRepository,
            List<PaymentGatewayClient> gatewayClients,
            PaymentGatewayProperties gatewayProperties,
            SecurityUtils securityUtils,
            TransactionTemplate transactionTemplate) {
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
        this.orderStatusHistoryRepository = orderStatusHistoryRepository;
        this.paymentAttemptRepository = paymentAttemptRepository;
        Map<String, PaymentGatewayClient> clientMap = new LinkedHashMap<>();
        if (gatewayClients != null) {
            for (PaymentGatewayClient client : gatewayClients) {
                clientMap.put(client.getProviderName().toUpperCase(Locale.ROOT), client);
            }
        }
        this.gatewayClients = Map.copyOf(clientMap);
        this.gatewayProperties = gatewayProperties;
        this.securityUtils = securityUtils;
        this.transactionTemplate = transactionTemplate;
    }

    public PaymentResponseDTO initiatePayment(PaymentRequestDTO request) {
        long waitTimeoutMs = gatewayProperties.resolveEffectiveInitiationWaitTimeoutMs();
        long deadlineNanos = System.nanoTime() + waitTimeoutMs * 1_000_000L;

        while (true) {
            InitiationStep step = executeWrite(() -> acquireInitiationStepLocked(request));
            switch (step.type()) {
                case DONE -> {
                    return step.response();
                }
                case WAIT_INFLIGHT -> {
                    if (System.nanoTime() >= deadlineNanos) {
                        throw new PaymentProcessingException(
                                HttpStatus.CONFLICT,
                                "Payment initiation is already in progress for this order; please retry shortly");
                    }
                    sleepQuietly(60L, "Interrupted while waiting for in-progress payment initiation");
                }
                case CHECK_EXISTING -> {
                    PaymentCandidate candidate = step.candidate();
                    PaymentGatewayClient client = step.client();
                    GatewayOrderStatus remoteStatus = client.fetchOrder(candidate.gatewayOrderId());
                    if ("PAID".equalsIgnoreCase(remoteStatus.orderStatus())) {
                        List<GatewayPaymentAttemptData> remoteAttempts =
                                client.fetchOrderPayments(candidate.gatewayOrderId());
                        SyncOutcome syncOutcome = executeWrite(() -> syncGatewayOutcomeLocked(
                                candidate.orderId(),
                                candidate.paymentId(),
                                remoteStatus,
                                remoteAttempts,
                                "INITIATE_SYNC",
                                null));
                        if (syncOutcome != null && syncOutcome.errorMessage() != null) {
                            throw new PaymentProcessingException(HttpStatus.BAD_GATEWAY, syncOutcome.errorMessage());
                        }
                        throw new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Order payment has already been completed");
                    }
                    boolean remotelyExpired = remoteStatus.orderStatus() != null
                            && !"ACTIVE".equalsIgnoreCase(remoteStatus.orderStatus());
                    boolean remoteTimeExpired = remoteStatus.sessionExpiresAt() != null
                            && !remoteStatus.sessionExpiresAt().isAfter(nowUtc());
                    if (!remotelyExpired && !remoteTimeExpired) {
                        return executeWrite(() -> reuseActiveSessionLocked(
                                candidate.paymentId(),
                                candidate.orderId(),
                                remoteStatus.sessionExpiresAt()));
                    }
                    executeWrite(() -> markSessionExpiredLocked(candidate.paymentId()));
                }
                case RECOVER_RESERVATION -> {
                    PaymentResponseDTO recovered = executeReservationRecovery(step, request);
                    if (recovered != null && step.requestedMethod().equalsIgnoreCase(recovered.getPaymentMethod())) {
                        return recovered;
                    }
                    // If recovered session was for a different method and remained ACTIVE/EXPIRED, re-evaluate loop
                }
                case CLAIMED -> {
                    InitiationContext context = step.context();
                    PaymentGatewayClient client = step.client();
                    GatewayCreateOrderRequest createReq = buildCreateOrderRequest(
                            step.claimedGatewayOrderId(),
                            step.frozenOrderExpiryTime(),
                            context,
                            request);

                    GatewayOrderSession createdSession;
                    try {
                        createdSession = client.createOrder(createReq);
                    } catch (PaymentProcessingException ex) {
                        if (isDuplicateOrderConflict(ex)) {
                            return recoverFromDuplicateConflict(
                                    step,
                                    request,
                                    "Recovery after HTTP 409 order_already_exists");
                        }
                        if (isDefinitePreCreationRejection(ex)) {
                            executeWrite(() -> releaseDefiniteFailedReservationLocked(
                                    context.orderId(),
                                    step.reservationPaymentId(),
                                    step.claimedGatewayOrderId(),
                                    step.expectedLeaseExpiry()));
                            throw ex;
                        }
                        if (isRateLimitError(ex)) {
                            executeWrite(() -> markReservationRetryableLocked(
                                    context.orderId(),
                                    step.reservationPaymentId(),
                                    step.claimedGatewayOrderId(),
                                    step.expectedLeaseExpiry(),
                                    ex.getMessage()));
                            throw ex;
                        }
                        executeWrite(() -> markReservationAmbiguousLocked(
                                context.orderId(),
                                step.reservationPaymentId(),
                                step.claimedGatewayOrderId(),
                                step.expectedLeaseExpiry(),
                                "Ambiguous order creation outcome: " + ex.getMessage(),
                                false));
                        throw ex;
                    } catch (RuntimeException ex) {
                        executeWrite(() -> markReservationAmbiguousLocked(
                                context.orderId(),
                                step.reservationPaymentId(),
                                step.claimedGatewayOrderId(),
                                step.expectedLeaseExpiry(),
                                "Ambiguous order creation exception: " + ex.getMessage(),
                                false));
                        throw ex;
                    }

                    int expiryMinutes = Math.max(5, gatewayProperties.getCashfree().getSessionExpiryMinutes());
                    WriteOutcome completion = executeWrite(() -> completeInitiationReservationLocked(
                            context.orderId(),
                            step.reservationPaymentId(),
                            step.claimedGatewayOrderId(),
                            step.expectedLeaseExpiry(),
                            context.method(),
                            request,
                            createdSession,
                            expiryMinutes));
                    if (completion.failure() != null) {
                        throw completion.failure();
                    }
                    return completion.response();
                }
            }
        }
    }

    public PaymentResponseDTO verifyPaymentById(Long paymentId) {
        PaymentVerificationRequestDTO request = new PaymentVerificationRequestDTO();
        request.setPaymentId(paymentId);
        return verifyPayment(request);
    }

    public PaymentResponseDTO verifyPayment(PaymentVerificationRequestDTO request) {
        VerificationPrecheck precheck = executeRead(() -> loadVerificationPrecheck(request));

        String configuredProvider = trim(gatewayProperties.getGatewayProvider()).toUpperCase(Locale.ROOT);
        PaymentGatewayClient client = gatewayClients.get(configuredProvider);
        if (client == null || !configuredProvider.equalsIgnoreCase(precheck.gatewayName())) {
            return executeWrite(() -> verifyLegacyHmacLocked(request));
        }

        // Query Cashfree authoritative order & attempt records outside DB locks
        GatewayOrderStatus remoteOrder = client.fetchOrder(precheck.gatewayOrderId());
        List<GatewayPaymentAttemptData> remoteAttempts = client.fetchOrderPayments(precheck.gatewayOrderId());

        SyncOutcome syncOutcome = executeWrite(() -> syncGatewayOutcomeLocked(
                precheck.orderId(),
                precheck.paymentId(),
                remoteOrder,
                remoteAttempts,
                "VERIFY_API",
                securityUtils.getCurrentUserId()));
        if (syncOutcome.errorMessage() != null) {
            throw new PaymentProcessingException(HttpStatus.BAD_REQUEST, syncOutcome.errorMessage());
        }
        return syncOutcome.response();
    }

    public PaymentResponseDTO getPaymentStatus(Long paymentId, boolean syncWithGateway) {
        if (syncWithGateway) {
            return verifyPaymentById(paymentId);
        }
        return getPaymentById(paymentId);
    }

    @Transactional(readOnly = true)
    public List<PaymentResponseDTO> getPaymentsForOrder(Long orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        securityUtils.requireOwnerOrAdmin(order.getUser().getId());

        List<Payment> payments = paymentRepository.findByOrderIdOrderByCreatedAtDesc(orderId).stream()
                .filter(p -> !isReservationStatus(p.getStatus()))
                .toList();
        return mapPaymentsWithAttempts(payments);
    }

    @Transactional(readOnly = true)
    public PaymentResponseDTO getPaymentById(Long paymentId) {
        Payment payment = paymentRepository.findByIdWithOrder(paymentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));
        securityUtils.requireOwnerOrAdmin(payment.getOrder().getUser().getId());
        return toPaymentResponseDTO(payment, fetchAttemptsForPayment(payment.getId()));
    }

    @Transactional(readOnly = true)
    public List<PaymentResponseDTO> getAdminPayments(String status, Boolean needsReconciliation, Long orderId) {
        List<Payment> base = orderId != null
                ? paymentRepository.findByOrderIdOrderByCreatedAtDesc(orderId)
                : paymentRepository.findAllWithOrderOrderByCreatedAtDesc();

        List<Payment> filtered = base.stream()
                .filter(p -> status == null || status.isBlank() || status.trim().equalsIgnoreCase(p.getStatus()))
                .filter(p -> needsReconciliation == null
                        || needsReconciliation.equals(Boolean.TRUE.equals(p.getNeedsReconciliation())))
                .toList();
        return mapPaymentsWithAttempts(filtered);
    }

    @Transactional(readOnly = true)
    public PaymentResponseDTO getAdminPaymentById(Long paymentId) {
        Payment payment = paymentRepository.findByIdWithOrder(paymentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));
        return toPaymentResponseDTO(payment, fetchAttemptsForPayment(payment.getId()));
    }

    /**
     * Applies authoritative verified payment attempt data under Order + Payment pessimistic locks.
     */
    public Payment applyAttemptOutcomeLocked(
            Order lockedOrder,
            Payment lockedPayment,
            GatewayPaymentAttemptData attemptData,
            User actor,
            String sourceLabel) {
        if (attemptData == null) {
            return lockedPayment;
        }
        validateGatewayAmountAndCurrency(lockedPayment, attemptData);
        upsertAttempt(lockedPayment, lockedOrder, attemptData);

        String normalizedStatus = attemptData.status() != null
                ? attemptData.status().trim().toUpperCase(Locale.ROOT)
                : "PENDING";

        if ("SUCCESS".equals(normalizedStatus)) {
            return handleSuccessLocked(lockedOrder, lockedPayment, attemptData, actor, sourceLabel);
        }

        if ("PAID".equalsIgnoreCase(lockedPayment.getStatus())) {
            // Authoritative PAID payment must never be downgraded by failed/dropped attempts or callbacks
            return lockedPayment;
        }

        if ("FAILED".equals(normalizedStatus)) {
            lockedPayment.setStatus("FAILED");
            lockedPayment.setFailureReason(firstNonBlank(
                    attemptData.errorDescription(),
                    attemptData.paymentMessage(),
                    "Payment attempt failed at gateway"));
            Payment saved = paymentRepository.save(lockedPayment);
            if (!isOrderPaidOrRefundState(lockedOrder.getPaymentStatus())
                    && !"CANCELLED".equalsIgnoreCase(lockedOrder.getStatus())) {
                lockedOrder.setPaymentStatus("FAILED");
                orderRepository.save(lockedOrder);
                publishNotification(OrderLifecycleNotificationEvent.paymentFailed(
                        lockedOrder, saved.getId(), attemptData.gatewayPaymentId()));
            }
            return saved;
        }

        if ("USER_DROPPED".equals(normalizedStatus) || "CANCELLED".equals(normalizedStatus)) {
            lockedPayment.setStatus("USER_DROPPED");
            lockedPayment.setFailureReason(firstNonBlank(
                    attemptData.paymentMessage(),
                    "Customer dropped or cancelled gateway checkout"));
            return paymentRepository.save(lockedPayment);
        }

        return paymentRepository.save(lockedPayment);
    }

    private InitiationStep acquireInitiationStepLocked(PaymentRequestDTO request) {
        Order order = orderRepository.findByIdForUpdate(request.getOrderId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        securityUtils.requireOwnerOrAdmin(order.getUser().getId());

        if ("CANCELLED".equalsIgnoreCase(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot pay for a cancelled order");
        }
        if (paymentRepository.existsByOrderIdAndStatus(order.getId(), "PAID")
                || isOrderPaidOrRefundState(order.getPaymentStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Order payment has already been completed");
        }

        String method = normalizePaymentMethod(request.getPaymentMethod());
        if ("COD".equals(method)) {
            return InitiationStep.done(initiateCodPaymentOnLockedOrder(order));
        }

        ensureGatewayConfigured();
        validateOnlineMethodDetails(method, request);

        String configuredProvider = trim(gatewayProperties.getGatewayProvider()).toUpperCase(Locale.ROOT);
        PaymentGatewayClient client = gatewayClients.get(configuredProvider);
        if (client == null) {
            return InitiationStep.done(createLegacyGatewayPaymentOnLockedOrder(order, method, request));
        }

        LocalDateTime now = nowUtc();
        long leaseSeconds = gatewayProperties.resolveEffectiveInitiationLeaseSeconds();
        int expiryMinutes = Math.max(5, gatewayProperties.getCashfree().getSessionExpiryMinutes());
        // Order lock already serializes this orderId; probe IDs non-lockingly first so 0-row lookups do not
        // acquire InnoDB supremum gap locks on idx_payment_order across unrelated concurrent orders.
        List<Long> existingPaymentIds = paymentRepository.findIdsByOrderIdOrderByCreatedAtDesc(order.getId());
        List<Payment> lockedPayments = existingPaymentIds.isEmpty()
                ? List.of()
                : paymentRepository.findAllByIdInForUpdate(existingPaymentIds);

        for (Payment p : lockedPayments) {
            if (isReservationStatus(p.getStatus())) {
                boolean leaseValid = p.getSessionExpiresAt() != null && p.getSessionExpiresAt().isAfter(now);
                if (leaseValid) {
                    return InitiationStep.waitInFlight();
                }
                // Preserve original gatewayOrderId and frozen expiry; extend lease monotonically to probe safely
                String priorStatus = p.getStatus().trim().toUpperCase(Locale.ROOT);
                LocalDateTime newLeaseExpiry = nextMonotonicLeaseExpiry(now, leaseSeconds, p.getSessionExpiresAt());
                p.setSessionExpiresAt(newLeaseExpiry);
                paymentRepository.saveAndFlush(p);

                User customer = order.getUser();
                InitiationContext context = new InitiationContext(
                        order.getId(),
                        order.getOrderNumber(),
                        order.getTotalAmount(),
                        p.getPaymentMethod(),
                        customer.getId(),
                        customer.getFullName(),
                        customer.getEmail(),
                        customer.getMobile(),
                        null);
                OffsetDateTime frozenOrderExpiry = computeFrozenOrderExpiry(p.getCreatedAt(), expiryMinutes);
                return InitiationStep.recoverReservation(
                        p.getId(),
                        p.getGatewayOrderId(),
                        newLeaseExpiry,
                        priorStatus,
                        frozenOrderExpiry,
                        method,
                        context,
                        client);
            }
        }

        PaymentCandidate reusableCandidate = lockedPayments.stream()
                .filter(p -> !isReservationStatus(p.getStatus())
                        && !"COD".equalsIgnoreCase(p.getPaymentMethod())
                        && p.getGatewayOrderId() != null
                        && p.getPaymentSessionId() != null)
                .findFirst()
                .filter(p -> p.getPaymentMethod().equalsIgnoreCase(method)
                        && ("PENDING".equalsIgnoreCase(p.getStatus())
                                || "USER_DROPPED".equalsIgnoreCase(p.getStatus())))
                .map(p -> new PaymentCandidate(
                        p.getId(),
                        order.getId(),
                        p.getPaymentMethod(),
                        p.getStatus(),
                        p.getGatewayName(),
                        p.getGatewayOrderId(),
                        p.getSessionExpiresAt()))
                .orElse(null);

        if (reusableCandidate != null) {
            boolean locallyExpired = reusableCandidate.sessionExpiresAt() != null
                    && !reusableCandidate.sessionExpiresAt().isAfter(now);
            if (!locallyExpired) {
                return InitiationStep.checkExisting(reusableCandidate, client);
            }
            markSessionExpiredLocked(reusableCandidate.paymentId());
        }

        String gatewayOrderId = generateGatewayOrderId(order.getId());
        LocalDateTime leaseExpiry = nextMonotonicLeaseExpiry(now, leaseSeconds, null);

        Payment reservation = new Payment();
        reservation.setOrder(order);
        reservation.setAmount(order.getTotalAmount());
        reservation.setCurrency("INR");
        reservation.setEnvironment("SANDBOX");
        reservation.setPaymentMethod(method);
        reservation.setStatus("INITIATING");
        reservation.setUpiApp(trimOrNull(request.getUpiApp()));
        reservation.setUpiId(trimOrNull(request.getUpiId()));
        reservation.setGatewayName(configuredProvider);
        reservation.setGatewayOrderId(gatewayOrderId);
        reservation.setSessionExpiresAt(leaseExpiry);
        Payment savedReservation = paymentRepository.saveAndFlush(reservation);

        User customer = order.getUser();
        InitiationContext context = new InitiationContext(
                order.getId(),
                order.getOrderNumber(),
                order.getTotalAmount(),
                method,
                customer.getId(),
                customer.getFullName(),
                customer.getEmail(),
                customer.getMobile(),
                null);
        OffsetDateTime frozenOrderExpiry = computeFrozenOrderExpiry(savedReservation.getCreatedAt(), expiryMinutes);
        return InitiationStep.claimed(
                savedReservation.getId(),
                gatewayOrderId,
                leaseExpiry,
                frozenOrderExpiry,
                context,
                client);
    }

    private PaymentResponseDTO initiateCodPaymentOnLockedOrder(Order order) {

        Payment payment = paymentRepository.findTopByOrderIdOrderByCreatedAtDesc(order.getId())
                .filter(p -> "COD".equalsIgnoreCase(p.getPaymentMethod()) && !"FAILED".equalsIgnoreCase(p.getStatus()))
                .orElseGet(Payment::new);
        payment.setOrder(order);
        payment.setAmount(order.getTotalAmount());
        payment.setCurrency("INR");
        payment.setEnvironment("OFFLINE");
        payment.setPaymentMethod("COD");
        payment.setStatus("COD_PENDING");
        payment.setGatewayName("OFFLINE_COD");
        payment.setFailureReason(null);

        order.setPaymentMethod("COD");
        order.setPaymentStatus("COD_PENDING");
        orderRepository.save(order);

        return toPaymentResponseDTO(paymentRepository.save(payment), List.of());
    }

    private PaymentResponseDTO createLegacyGatewayPaymentOnLockedOrder(
            Order order,
            String method,
            PaymentRequestDTO request) {

        Payment payment = new Payment();
        payment.setOrder(order);
        payment.setAmount(order.getTotalAmount());
        payment.setCurrency("INR");
        payment.setEnvironment(trim(gatewayProperties.getEnvironment()).isBlank()
                ? "SANDBOX"
                : trim(gatewayProperties.getEnvironment()).toUpperCase(Locale.ROOT));
        payment.setPaymentMethod(method);
        payment.setStatus("PENDING");
        payment.setUpiApp(trimOrNull(request.getUpiApp()));
        payment.setUpiId(trimOrNull(request.getUpiId()));
        payment.setGatewayName(trim(gatewayProperties.getGatewayProvider()));
        payment.setGatewayOrderId("pg_ord_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));

        order.setPaymentMethod(method);
        order.setPaymentStatus("PENDING");
        orderRepository.save(order);

        Payment saved = paymentRepository.save(payment);
        return toPaymentResponseDTO(saved, List.of());
    }

    private PaymentResponseDTO reuseActiveSessionLocked(
            Long paymentId,
            Long orderId,
            LocalDateTime refreshedExpiry) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        if ("CANCELLED".equalsIgnoreCase(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot pay for a cancelled order");
        }
        if (paymentRepository.existsByOrderIdAndStatus(order.getId(), "PAID")
                || isOrderPaidOrRefundState(order.getPaymentStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Order payment has already been completed");
        }

        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));
        payment.setStatus("PENDING");
        payment.setFailureReason(null);
        if (refreshedExpiry != null) {
            payment.setSessionExpiresAt(refreshedExpiry);
        }
        order.setPaymentStatus("PENDING");
        orderRepository.save(order);

        Payment saved = paymentRepository.save(payment);
        return toPaymentResponseDTO(saved, fetchAttemptsForPayment(saved.getId()));
    }

    private Void markSessionExpiredLocked(Long paymentId) {
        paymentRepository.findByIdForUpdate(paymentId).ifPresent(payment -> {
            if (!"PAID".equalsIgnoreCase(payment.getStatus())) {
                payment.setStatus("EXPIRED");
                payment.setFailureReason("Previous payment session expired");
                paymentRepository.save(payment);
            }
        });
        return null;
    }

    private PaymentResponseDTO executeReservationRecovery(InitiationStep step, PaymentRequestDTO request) {
        InitiationContext context = step.context();
        PaymentGatewayClient client = step.client();
        String gatewayOrderId = step.claimedGatewayOrderId();

        RemoteProbeOutcome probe = probeRemoteOrderWithRetries(client, gatewayOrderId);
        if (probe.error() != null) {
            boolean wasRetryable = "INITIATING_RETRYABLE".equalsIgnoreCase(step.priorReservationStatus());
            executeWrite(() -> {
                if (wasRetryable) {
                    return markReservationRetryableLocked(
                            context.orderId(),
                            step.reservationPaymentId(),
                            gatewayOrderId,
                            step.expectedLeaseExpiry(),
                            "Gateway order lookup failed during rate-limit recovery: " + probe.error().getMessage());
                }
                return markReservationAmbiguousLocked(
                        context.orderId(),
                        step.reservationPaymentId(),
                        gatewayOrderId,
                        step.expectedLeaseExpiry(),
                        "Gateway order lookup failed during recovery: " + probe.error().getMessage(),
                        false);
            });
            throw probe.error();
        }

        if (probe.remoteOrder() != null) {
            return applyRecoveredRemoteOrder(step, probe.remoteOrder());
        }

        // Probe confirmed 404 after bounded re-probes.
        boolean isRetryablePrior = "INITIATING_RETRYABLE".equalsIgnoreCase(step.priorReservationStatus());
        OffsetDateTime nowUtc = OffsetDateTime.now(ZoneOffset.UTC);
        // Only retry POST if the prior failure was 429 AND frozen order expiry still has > 1 minute remaining.
        boolean safeToRetryPost = isRetryablePrior
                && step.frozenOrderExpiryTime() != null
                && step.frozenOrderExpiryTime().isAfter(nowUtc.plusMinutes(1));
        if (!safeToRetryPost) {
            if (isRetryablePrior && step.frozenOrderExpiryTime() != null) {
                if (!step.frozenOrderExpiryTime().isAfter(nowUtc)) {
                    // Frozen order_expiry_time has elapsed and GET confirmed 404: an active remote order cannot exist.
                    WriteOutcome expiredOutcome = executeWrite(() -> expireRetryableReservationLocked(
                            context.orderId(),
                            step.reservationPaymentId(),
                            gatewayOrderId,
                            step.expectedLeaseExpiry(),
                            step.requestedMethod()));
                    if (expiredOutcome.failure() != null) {
                        throw expiredOutcome.failure();
                    }
                    return expiredOutcome.response();
                }
                executeWrite(() -> markReservationRetryableLocked(
                        context.orderId(),
                        step.reservationPaymentId(),
                        gatewayOrderId,
                        step.expectedLeaseExpiry(),
                        "Rate-limited gateway initiation is nearing frozen expiry; retry shortly"));
                throw new PaymentProcessingException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Previous payment initiation attempt is expiring; please retry shortly");
            }
            executeWrite(() -> markReservationAmbiguousLocked(
                    context.orderId(),
                    step.reservationPaymentId(),
                    gatewayOrderId,
                    step.expectedLeaseExpiry(),
                    "Gateway order outcome remained uncertain after bounded verification probes",
                    false));
            throw new PaymentProcessingException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Unable to confirm payment session status at gateway; please retry shortly");
        }

        GatewayCreateOrderRequest retryCreateReq = buildCreateOrderRequest(
                gatewayOrderId,
                step.frozenOrderExpiryTime(),
                context,
                request);
        try {
            GatewayOrderSession createdSession = client.createOrder(retryCreateReq);
            int expiryMinutes = Math.max(5, gatewayProperties.getCashfree().getSessionExpiryMinutes());
            WriteOutcome completion = executeWrite(() -> completeInitiationReservationLocked(
                    context.orderId(),
                    step.reservationPaymentId(),
                    gatewayOrderId,
                    step.expectedLeaseExpiry(),
                    context.method(),
                    request,
                    createdSession,
                    expiryMinutes));
            if (completion.failure() != null) {
                throw completion.failure();
            }
            return completion.response();
        } catch (PaymentProcessingException ex) {
            if (isDuplicateOrderConflict(ex)) {
                return recoverFromDuplicateConflict(
                        step,
                        request,
                        "Recovery after HTTP 409 order_already_exists on safe retry");
            }
            if (isDefinitePreCreationRejection(ex)) {
                executeWrite(() -> releaseDefiniteFailedReservationLocked(
                        context.orderId(),
                        step.reservationPaymentId(),
                        gatewayOrderId,
                        step.expectedLeaseExpiry()));
                throw ex;
            }
            if (isRateLimitError(ex)) {
                executeWrite(() -> markReservationRetryableLocked(
                        context.orderId(),
                        step.reservationPaymentId(),
                        gatewayOrderId,
                        step.expectedLeaseExpiry(),
                        ex.getMessage()));
                throw ex;
            }
            executeWrite(() -> markReservationAmbiguousLocked(
                    context.orderId(),
                    step.reservationPaymentId(),
                    gatewayOrderId,
                    step.expectedLeaseExpiry(),
                    "Ambiguous outcome on safe retry: " + ex.getMessage(),
                    false));
            throw ex;
        }
    }

    private PaymentResponseDTO recoverFromDuplicateConflict(
            InitiationStep step,
            PaymentRequestDTO request,
            String contextNote) {
        InitiationContext context = step.context();
        PaymentGatewayClient client = step.client();
        String gatewayOrderId = step.claimedGatewayOrderId();

        RemoteProbeOutcome probe = probeRemoteOrderWithRetries(client, gatewayOrderId);
        if (probe.error() != null) {
            executeWrite(() -> markReservationAmbiguousLocked(
                    context.orderId(),
                    step.reservationPaymentId(),
                    gatewayOrderId,
                    step.expectedLeaseExpiry(),
                    contextNote + " failed: " + probe.error().getMessage(),
                    false));
            throw probe.error();
        }
        if (probe.remoteOrder() == null) {
            executeWrite(() -> markReservationAmbiguousLocked(
                    context.orderId(),
                    step.reservationPaymentId(),
                    gatewayOrderId,
                    step.expectedLeaseExpiry(),
                    contextNote + ": gateway reported 409 conflict but GET returned repeated 404",
                    false));
            throw new PaymentProcessingException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Gateway reported an existing payment session that is not yet retrievable; please retry shortly");
        }
        return applyRecoveredRemoteOrder(step, probe.remoteOrder());
    }

    private PaymentResponseDTO applyRecoveredRemoteOrder(InitiationStep step, GatewayOrderStatus remoteOrder) {
        InitiationContext context = step.context();
        String gatewayOrderId = step.claimedGatewayOrderId();

        if ("PAID".equalsIgnoreCase(remoteOrder.orderStatus())) {
            List<GatewayPaymentAttemptData> remoteAttempts;
            try {
                remoteAttempts = step.client().fetchOrderPayments(gatewayOrderId);
            } catch (RuntimeException ex) {
                executeWrite(() -> markReservationAmbiguousLocked(
                        context.orderId(),
                        step.reservationPaymentId(),
                        gatewayOrderId,
                        step.expectedLeaseExpiry(),
                        "Gateway order reported PAID during recovery, but attempt lookup failed: "
                                + ex.getMessage(),
                        true));
                throw ex;
            }
            WriteOutcome paidOutcome = executeWrite(() -> syncRecoveredPaidReservationLocked(
                    context.orderId(),
                    step.reservationPaymentId(),
                    gatewayOrderId,
                    step.expectedLeaseExpiry(),
                    remoteOrder,
                    remoteAttempts));
            if (paidOutcome.failure() != null) {
                throw paidOutcome.failure();
            }
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Order payment has already been completed");
        }

        WriteOutcome outcome = executeWrite(() -> completeRecoveredOrderLocked(
                context.orderId(),
                step.reservationPaymentId(),
                gatewayOrderId,
                step.expectedLeaseExpiry(),
                remoteOrder));
        if (outcome.failure() != null) {
            throw outcome.failure();
        }
        return outcome.response();
    }

    private RemoteProbeOutcome probeRemoteOrderWithRetries(PaymentGatewayClient client, String gatewayOrderId) {
        int extraProbes = Math.max(0, gatewayProperties.getRecoveryReprobeCount());
        long delayMs = Math.max(10L, gatewayProperties.getRecoveryReprobeDelayMs());

        for (int attempt = 0; attempt <= extraProbes; attempt++) {
            try {
                GatewayOrderStatus status = client.fetchOrder(gatewayOrderId);
                return new RemoteProbeOutcome(status, null);
            } catch (PaymentProcessingException ex) {
                if (isNotFoundError(ex)) {
                    if (attempt < extraProbes) {
                        sleepQuietly(delayMs, "Interrupted during gateway recovery verification delay");
                        continue;
                    }
                    return new RemoteProbeOutcome(null, null);
                }
                return new RemoteProbeOutcome(null, ex);
            }
        }
        return new RemoteProbeOutcome(null, null);
    }

    private Void releaseDefiniteFailedReservationLocked(
            Long orderId,
            Long reservationPaymentId,
            String expectedGatewayOrderId,
            LocalDateTime expectedLeaseExpiry) {
        if (orderRepository.findByIdForUpdate(orderId).isEmpty()) {
            return null;
        }
        paymentRepository.findByIdForUpdate(reservationPaymentId).ifPresent(reservation -> {
            if (isFencedOwner(reservation, expectedGatewayOrderId, expectedLeaseExpiry)) {
                paymentRepository.delete(reservation);
                paymentRepository.flush();
            }
        });
        return null;
    }

    private Void markReservationRetryableLocked(
            Long orderId,
            Long reservationPaymentId,
            String expectedGatewayOrderId,
            LocalDateTime expectedLeaseExpiry,
            String reason) {
        return updateReservationFailureStateLocked(
                orderId,
                reservationPaymentId,
                expectedGatewayOrderId,
                expectedLeaseExpiry,
                "INITIATING_RETRYABLE",
                reason,
                false);
    }

    private Void markReservationAmbiguousLocked(
            Long orderId,
            Long reservationPaymentId,
            String expectedGatewayOrderId,
            LocalDateTime expectedLeaseExpiry,
            String reason,
            boolean needsReconciliation) {
        return updateReservationFailureStateLocked(
                orderId,
                reservationPaymentId,
                expectedGatewayOrderId,
                expectedLeaseExpiry,
                "INITIATING_AMBIGUOUS",
                reason,
                needsReconciliation);
    }

    private Void updateReservationFailureStateLocked(
            Long orderId,
            Long reservationPaymentId,
            String expectedGatewayOrderId,
            LocalDateTime expectedLeaseExpiry,
            String newStatus,
            String reason,
            boolean needsReconciliation) {
        if (orderRepository.findByIdForUpdate(orderId).isEmpty()) {
            return null;
        }
        paymentRepository.findByIdForUpdate(reservationPaymentId).ifPresent(reservation -> {
            if (isFencedOwner(reservation, expectedGatewayOrderId, expectedLeaseExpiry)) {
                reservation.setStatus(newStatus);
                reservation.setSessionExpiresAt(expiredLeaseTimestamp());
                reservation.setFailureReason(truncate(reason, 500));
                if (needsReconciliation) {
                    reservation.setNeedsReconciliation(true);
                    reservation.setReconciliationReason(truncate(reason, 500));
                }
                paymentRepository.saveAndFlush(reservation);
            }
        });
        return null;
    }

    private WriteOutcome completeRecoveredOrderLocked(
            Long orderId,
            Long reservationPaymentId,
            String expectedGatewayOrderId,
            LocalDateTime expectedLeaseExpiry,
            GatewayOrderStatus remoteOrder) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        Payment reservation = paymentRepository.findByIdForUpdate(reservationPaymentId).orElse(null);
        if (!isFencedOwner(reservation, expectedGatewayOrderId, expectedLeaseExpiry)) {
            return resolveFencedActiveOrFail(order, reservation != null ? reservation.getPaymentMethod() : "UPI");
        }

        String mismatch = validateRecoveredOrderMetadata(order, reservation, remoteOrder);
        if (mismatch != null) {
            reservation.setStatus("INITIATING_AMBIGUOUS");
            reservation.setSessionExpiresAt(expiredLeaseTimestamp());
            reservation.setNeedsReconciliation(true);
            reservation.setReconciliationReason(truncate(mismatch, 500));
            reservation.setFailureReason(truncate(mismatch, 500));
            paymentRepository.saveAndFlush(reservation);
            return WriteOutcome.fail(new PaymentProcessingException(HttpStatus.BAD_GATEWAY, mismatch));
        }

        String statusUpper = remoteOrder.orderStatus() != null
                ? remoteOrder.orderStatus().trim().toUpperCase(Locale.ROOT)
                : "";

        if ("EXPIRED".equals(statusUpper) || "TERMINATED".equals(statusUpper)) {
            reservation.setStatus("EXPIRED");
            reservation.setGatewayCfOrderId(remoteOrder.gatewayCfOrderId());
            reservation.setPaymentSessionId(trimOrNull(remoteOrder.paymentSessionId()));
            if (remoteOrder.sessionExpiresAt() != null) {
                reservation.setSessionExpiresAt(remoteOrder.sessionExpiresAt());
            } else {
                reservation.setSessionExpiresAt(expiredLeaseTimestamp());
            }
            reservation.setFailureReason("Recovered gateway order is " + statusUpper.toLowerCase(Locale.ROOT));
            paymentRepository.saveAndFlush(reservation);
            return WriteOutcome.fail(new PaymentProcessingException(
                    HttpStatus.CONFLICT,
                    "Previous payment gateway session " + statusUpper.toLowerCase(Locale.ROOT)
                            + "; retry initiation to start a new session"));
        }

        if (!"ACTIVE".equals(statusUpper)) {
            String msg = "Unexpected gateway order status during recovery: " + statusUpper;
            reservation.setStatus("INITIATING_AMBIGUOUS");
            reservation.setSessionExpiresAt(expiredLeaseTimestamp());
            reservation.setNeedsReconciliation(true);
            reservation.setReconciliationReason(truncate(msg, 500));
            reservation.setFailureReason(truncate(msg, 500));
            paymentRepository.saveAndFlush(reservation);
            return WriteOutcome.fail(new PaymentProcessingException(HttpStatus.BAD_GATEWAY, msg));
        }

        String recoveredSessionId = trimOrNull(remoteOrder.paymentSessionId());
        if (recoveredSessionId == null) {
            String msg = "Recovered Cashfree ACTIVE order is missing payment_session_id";
            reservation.setStatus("INITIATING_AMBIGUOUS");
            reservation.setSessionExpiresAt(expiredLeaseTimestamp());
            reservation.setNeedsReconciliation(true);
            reservation.setReconciliationReason(msg);
            reservation.setFailureReason(msg);
            paymentRepository.saveAndFlush(reservation);
            return WriteOutcome.fail(new PaymentProcessingException(HttpStatus.BAD_GATEWAY, msg));
        }

        if ("CANCELLED".equalsIgnoreCase(order.getStatus())) {
            reservation.setStatus("EXPIRED");
            reservation.setGatewayCfOrderId(remoteOrder.gatewayCfOrderId());
            reservation.setPaymentSessionId(recoveredSessionId);
            reservation.setSessionExpiresAt(expiredLeaseTimestamp());
            reservation.setFailureReason("Order was cancelled before recovered session could be used");
            paymentRepository.saveAndFlush(reservation);
            return WriteOutcome.fail(
                    new ResponseStatusException(HttpStatus.CONFLICT, "Order was cancelled before session could be saved"));
        }
        if (paymentRepository.existsByOrderIdAndStatus(order.getId(), "PAID")
                || isOrderPaidOrRefundState(order.getPaymentStatus())) {
            reservation.setStatus("EXPIRED");
            reservation.setSessionExpiresAt(expiredLeaseTimestamp());
            reservation.setFailureReason("Order payment has already been completed");
            paymentRepository.saveAndFlush(reservation);
            return WriteOutcome.fail(
                    new ResponseStatusException(HttpStatus.CONFLICT, "Order payment has already been completed"));
        }

        int expiryMinutes = Math.max(5, gatewayProperties.getCashfree().getSessionExpiryMinutes());
        reservation.setStatus("PENDING");
        reservation.setGatewayCfOrderId(remoteOrder.gatewayCfOrderId());
        reservation.setPaymentSessionId(recoveredSessionId);
        reservation.setSessionExpiresAt(remoteOrder.sessionExpiresAt() != null
                ? remoteOrder.sessionExpiresAt()
                : nowUtc().plusMinutes(expiryMinutes));
        reservation.setFailureReason(null);

        order.setPaymentMethod(reservation.getPaymentMethod());
        order.setPaymentStatus("PENDING");
        orderRepository.save(order);

        Payment saved = paymentRepository.save(reservation);
        return WriteOutcome.ok(toPaymentResponseDTO(saved, fetchAttemptsForPayment(saved.getId())));
    }

    private WriteOutcome expireRetryableReservationLocked(
            Long orderId,
            Long reservationPaymentId,
            String expectedGatewayOrderId,
            LocalDateTime expectedLeaseExpiry,
            String requestedMethod) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        Payment reservation = paymentRepository.findByIdForUpdate(reservationPaymentId).orElse(null);
        if (!isFencedOwner(reservation, expectedGatewayOrderId, expectedLeaseExpiry)) {
            return resolveFencedActiveOrFail(order, requestedMethod);
        }

        if ("CANCELLED".equalsIgnoreCase(order.getStatus())) {
            reservation.setStatus("EXPIRED");
            reservation.setSessionExpiresAt(expiredLeaseTimestamp());
            reservation.setFailureReason("Order was cancelled before rate-limited reservation could complete");
            paymentRepository.saveAndFlush(reservation);
            return WriteOutcome.fail(
                    new ResponseStatusException(HttpStatus.CONFLICT, "Order was cancelled before session could be saved"));
        }
        if (paymentRepository.existsByOrderIdAndStatus(order.getId(), "PAID")
                || isOrderPaidOrRefundState(order.getPaymentStatus())) {
            reservation.setStatus("EXPIRED");
            reservation.setSessionExpiresAt(expiredLeaseTimestamp());
            reservation.setFailureReason("Order payment has already been completed");
            paymentRepository.saveAndFlush(reservation);
            return WriteOutcome.fail(
                    new ResponseStatusException(HttpStatus.CONFLICT, "Order payment has already been completed"));
        }

        reservation.setStatus("EXPIRED");
        reservation.setSessionExpiresAt(expiredLeaseTimestamp());
        reservation.setFailureReason("Rate-limited initiation reservation expired after repeated 404 lookups");
        paymentRepository.saveAndFlush(reservation);
        return WriteOutcome.ok(null);
    }

    private WriteOutcome syncRecoveredPaidReservationLocked(
            Long orderId,
            Long reservationPaymentId,
            String expectedGatewayOrderId,
            LocalDateTime expectedLeaseExpiry,
            GatewayOrderStatus remoteOrder,
            List<GatewayPaymentAttemptData> remoteAttempts) {
        Order lockedOrder = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        Payment reservation = paymentRepository.findByIdForUpdate(reservationPaymentId).orElse(null);
        if (!isFencedOwner(reservation, expectedGatewayOrderId, expectedLeaseExpiry)) {
            return WriteOutcome.ok(null);
        }
        String mismatch = validateRecoveredOrderMetadata(lockedOrder, reservation, remoteOrder);
        if (mismatch != null) {
            reservation.setStatus("INITIATING_AMBIGUOUS");
            reservation.setSessionExpiresAt(expiredLeaseTimestamp());
            reservation.setNeedsReconciliation(true);
            reservation.setReconciliationReason(truncate(mismatch, 500));
            paymentRepository.saveAndFlush(reservation);
            return WriteOutcome.fail(new PaymentProcessingException(HttpStatus.BAD_GATEWAY, mismatch));
        }
        if (reservation.getGatewayCfOrderId() == null && remoteOrder.gatewayCfOrderId() != null) {
            reservation.setGatewayCfOrderId(remoteOrder.gatewayCfOrderId());
        }
        if (reservation.getPaymentSessionId() == null && remoteOrder.paymentSessionId() != null) {
            reservation.setPaymentSessionId(remoteOrder.paymentSessionId());
        }
        paymentRepository.saveAndFlush(reservation);

        SyncOutcome outcome = syncGatewayOutcomeLocked(
                orderId,
                reservationPaymentId,
                remoteOrder,
                remoteAttempts,
                "RECOVERY_SYNC",
                null);
        if (outcome.errorMessage() != null) {
            reservation.setStatus("INITIATING_AMBIGUOUS");
            reservation.setSessionExpiresAt(expiredLeaseTimestamp());
            reservation.setNeedsReconciliation(true);
            reservation.setReconciliationReason(truncate(outcome.errorMessage(), 500));
            paymentRepository.saveAndFlush(reservation);
            return WriteOutcome.fail(new PaymentProcessingException(HttpStatus.BAD_GATEWAY, outcome.errorMessage()));
        }
        return WriteOutcome.ok(outcome.response());
    }

    private WriteOutcome completeInitiationReservationLocked(
            Long orderId,
            Long reservationPaymentId,
            String expectedGatewayOrderId,
            LocalDateTime expectedLeaseExpiry,
            String method,
            PaymentRequestDTO request,
            GatewayOrderSession session,
            int expiryMinutes) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        Payment reservation = paymentRepository.findByIdForUpdate(reservationPaymentId).orElse(null);
        boolean ownsReservation = isFencedOwner(reservation, expectedGatewayOrderId, expectedLeaseExpiry);

        if ("CANCELLED".equalsIgnoreCase(order.getStatus())) {
            if (ownsReservation) {
                reservation.setStatus("EXPIRED");
                reservation.setGatewayCfOrderId(session.gatewayCfOrderId());
                reservation.setPaymentSessionId(session.paymentSessionId());
                reservation.setSessionExpiresAt(expiredLeaseTimestamp());
                reservation.setFailureReason("Order was cancelled before session could be saved");
                paymentRepository.saveAndFlush(reservation);
            }
            return WriteOutcome.fail(
                    new ResponseStatusException(HttpStatus.CONFLICT, "Order was cancelled before session could be saved"));
        }
        if (paymentRepository.existsByOrderIdAndStatus(order.getId(), "PAID")
                || isOrderPaidOrRefundState(order.getPaymentStatus())) {
            if (ownsReservation) {
                reservation.setStatus("EXPIRED");
                reservation.setGatewayCfOrderId(session.gatewayCfOrderId());
                reservation.setPaymentSessionId(session.paymentSessionId());
                reservation.setSessionExpiresAt(expiredLeaseTimestamp());
                reservation.setFailureReason("Order payment has already been completed");
                paymentRepository.saveAndFlush(reservation);
            }
            return WriteOutcome.fail(
                    new ResponseStatusException(HttpStatus.CONFLICT, "Order payment has already been completed"));
        }

        if (!ownsReservation) {
            return resolveFencedActiveOrFail(order, method);
        }

        reservation.setOrder(order);
        reservation.setAmount(order.getTotalAmount());
        reservation.setCurrency(session.orderCurrency() != null ? session.orderCurrency() : "INR");
        reservation.setEnvironment(session.environment() != null ? session.environment() : "SANDBOX");
        reservation.setPaymentMethod(method);
        reservation.setStatus("PENDING");
        reservation.setUpiApp(trimOrNull(request.getUpiApp()));
        reservation.setUpiId(trimOrNull(request.getUpiId()));
        reservation.setGatewayName(session.providerName());
        reservation.setGatewayOrderId(session.gatewayOrderId());
        reservation.setGatewayCfOrderId(session.gatewayCfOrderId());
        reservation.setPaymentSessionId(session.paymentSessionId());
        reservation.setSessionExpiresAt(session.sessionExpiresAt() != null
                ? session.sessionExpiresAt()
                : nowUtc().plusMinutes(expiryMinutes));
        reservation.setFailureReason(null);

        order.setPaymentMethod(method);
        order.setPaymentStatus("PENDING");
        orderRepository.save(order);

        Payment saved = paymentRepository.save(reservation);
        return WriteOutcome.ok(toPaymentResponseDTO(saved, List.of()));
    }

    private WriteOutcome resolveFencedActiveOrFail(Order order, String method) {
        Payment concurrentActive = paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId()).stream()
                .filter(p -> method.equalsIgnoreCase(p.getPaymentMethod())
                        && ("PENDING".equalsIgnoreCase(p.getStatus())
                                || "USER_DROPPED".equalsIgnoreCase(p.getStatus()))
                        && p.getGatewayOrderId() != null
                        && p.getPaymentSessionId() != null
                        && (p.getSessionExpiresAt() == null
                                || p.getSessionExpiresAt().isAfter(nowUtc())))
                .findFirst()
                .orElse(null);
        if (concurrentActive != null) {
            return WriteOutcome.ok(toPaymentResponseDTO(concurrentActive, fetchAttemptsForPayment(concurrentActive.getId())));
        }
        return WriteOutcome.fail(new PaymentProcessingException(
                HttpStatus.CONFLICT,
                "Payment initiation reservation was superseded before completion; please retry"));
    }

    private VerificationPrecheck loadVerificationPrecheck(PaymentVerificationRequestDTO request) {
        Payment payment = paymentRepository.findByIdWithOrder(request.getPaymentId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment record not found"));

        Order order = payment.getOrder();
        securityUtils.requireOwnerOrAdmin(order.getUser().getId());

        if (isReservationStatus(payment.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Payment session initiation is still in progress");
        }
        if ("COD".equalsIgnoreCase(payment.getPaymentMethod())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Cash on Delivery payments are settled upon delivery rather than gateway verification");
        }
        ensureGatewayConfigured();

        if (request.getGatewayOrderId() != null && !request.getGatewayOrderId().isBlank()) {
            if (payment.getGatewayOrderId() == null
                    || !payment.getGatewayOrderId().equals(request.getGatewayOrderId().trim())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Gateway order ID does not match");
            }
        }

        return new VerificationPrecheck(
                payment.getId(),
                order.getId(),
                payment.getGatewayName(),
                payment.getGatewayOrderId(),
                payment.getStatus());
    }

    private PaymentResponseDTO verifyLegacyHmacLocked(PaymentVerificationRequestDTO request) {
        Payment payment = paymentRepository.findById(request.getPaymentId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment record not found"));
        Order order = orderRepository.findById(payment.getOrder().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        securityUtils.requireOwnerOrAdmin(order.getUser().getId());

        if ("PAID".equalsIgnoreCase(payment.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment is already verified");
        }
        if ("COD".equalsIgnoreCase(payment.getPaymentMethod())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Cash on Delivery payments are settled upon delivery rather than gateway verification");
        }

        ensureGatewayConfigured();

        String reqGatewayOrderId = trim(request.getGatewayOrderId());
        String reqGatewayPaymentId = trim(request.getGatewayPaymentId());
        String reqGatewaySignature = trim(request.getGatewaySignature());

        if (payment.getGatewayOrderId() == null || !payment.getGatewayOrderId().equals(reqGatewayOrderId)) {
            markPaymentFailed(payment, order, "Gateway order ID mismatch");
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Gateway order ID does not match");
        }

        String payload = payment.getGatewayOrderId() + "|" + reqGatewayPaymentId;
        if (reqGatewayPaymentId.isBlank()
                || reqGatewaySignature.isBlank()
                || !verifyHmacSha256(payload, trim(gatewayProperties.getGatewayKeySecret()), reqGatewaySignature)) {
            markPaymentFailed(payment, order, "Payment signature verification failed");
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment verification signature");
        }

        payment.setGatewayPaymentId(reqGatewayPaymentId);
        payment.setGatewaySignature(reqGatewaySignature);
        payment.setVerifiedAt(nowUtc());
        payment.setStatus("PAID");
        payment.setFailureReason(null);
        Payment saved = paymentRepository.save(payment);

        order.setPaymentStatus("PAID");
        String previousOrderStatus = order.getStatus();
        if ("PENDING".equalsIgnoreCase(previousOrderStatus)) {
            order.setStatus("CONFIRMED");
            OrderStatusHistory history = new OrderStatusHistory();
            history.setOrder(order);
            history.setPreviousStatus(previousOrderStatus);
            history.setNewStatus("CONFIRMED");
            history.setChangedBy(order.getUser());
            history.setDescription("Online payment verified via " + payment.getPaymentMethod());
            orderStatusHistoryRepository.save(history);
        }
        orderRepository.save(order);
        publishNotification(OrderLifecycleNotificationEvent.paymentSuccess(order, saved.getAmount()));

        return toPaymentResponseDTO(saved, fetchAttemptsForPayment(saved.getId()));
    }

    private SyncOutcome syncGatewayOutcomeLocked(
            Long orderId,
            Long paymentId,
            GatewayOrderStatus remoteOrder,
            List<GatewayPaymentAttemptData> remoteAttempts,
            String sourceLabel,
            Long actorUserId) {
        Order lockedOrder = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        Payment lockedPayment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));

        if (remoteOrder != null && ("ACTIVE".equalsIgnoreCase(remoteOrder.orderStatus())
                || "PAID".equalsIgnoreCase(remoteOrder.orderStatus()))) {
            String remoteMetadataError = validateRecoveredOrderMetadata(lockedOrder, lockedPayment, remoteOrder);
            if (remoteMetadataError != null) {
                lockedPayment.setNeedsReconciliation(true);
                lockedPayment.setReconciliationReason(truncate(remoteMetadataError, 500));
                Payment saved = paymentRepository.save(lockedPayment);
                return new SyncOutcome(
                        toPaymentResponseDTO(saved, fetchAttemptsForPayment(saved.getId())),
                        remoteMetadataError);
            }
        }
        if (remoteOrder != null && remoteOrder.orderAmount() != null
                && lockedPayment.getAmount().compareTo(remoteOrder.orderAmount()) != 0) {
            lockedPayment.setNeedsReconciliation(true);
            lockedPayment.setReconciliationReason(
                    "Gateway order amount mismatch: expected " + lockedPayment.getAmount()
                            + ", got " + remoteOrder.orderAmount());
            Payment saved = paymentRepository.save(lockedPayment);
            return new SyncOutcome(
                    toPaymentResponseDTO(saved, fetchAttemptsForPayment(saved.getId())),
                    "Gateway order amount mismatch");
        }
        if (remoteOrder != null && remoteOrder.orderCurrency() != null
                && !lockedPayment.getCurrency().equalsIgnoreCase(remoteOrder.orderCurrency())) {
            lockedPayment.setNeedsReconciliation(true);
            lockedPayment.setReconciliationReason(
                    "Gateway order currency mismatch: expected " + lockedPayment.getCurrency()
                            + ", got " + remoteOrder.orderCurrency());
            Payment saved = paymentRepository.save(lockedPayment);
            return new SyncOutcome(
                    toPaymentResponseDTO(saved, fetchAttemptsForPayment(saved.getId())),
                    "Gateway order currency mismatch");
        }

        List<GatewayPaymentAttemptData> orderedAttempts = new ArrayList<>(
                remoteAttempts != null ? remoteAttempts : List.of());
        orderedAttempts.sort(Comparator.comparing(
                GatewayPaymentAttemptData::paymentTime,
                Comparator.nullsLast(Comparator.naturalOrder())));

        User actor = (actorUserId != null && userRepository != null)
                ? userRepository.findById(actorUserId).orElse(lockedOrder.getUser())
                : lockedOrder.getUser();

        List<GatewayPaymentAttemptData> successAttempts = new ArrayList<>();
        for (GatewayPaymentAttemptData attempt : orderedAttempts) {
            if ("SUCCESS".equalsIgnoreCase(attempt.status())) {
                successAttempts.add(attempt);
            } else {
                try {
                    lockedPayment = applyAttemptOutcomeLocked(lockedOrder, lockedPayment, attempt, actor, sourceLabel);
                } catch (PaymentProcessingException mismatchEx) {
                    return new SyncOutcome(
                            toPaymentResponseDTO(lockedPayment, fetchAttemptsForPayment(lockedPayment.getId())),
                            mismatchEx.getMessage());
                }
            }
        }

        for (GatewayPaymentAttemptData successAttempt : successAttempts) {
            try {
                lockedPayment = applyAttemptOutcomeLocked(
                        lockedOrder, lockedPayment, successAttempt, actor, sourceLabel);
            } catch (PaymentProcessingException mismatchEx) {
                return new SyncOutcome(
                        toPaymentResponseDTO(lockedPayment, fetchAttemptsForPayment(lockedPayment.getId())),
                        mismatchEx.getMessage());
            }
        }

        if (successAttempts.isEmpty() && !"PAID".equalsIgnoreCase(lockedPayment.getStatus()) && remoteOrder != null) {
            if ("EXPIRED".equalsIgnoreCase(remoteOrder.orderStatus())
                    || "TERMINATED".equalsIgnoreCase(remoteOrder.orderStatus())) {
                lockedPayment.setStatus("EXPIRED");
                lockedPayment.setFailureReason(
                        "Gateway order session " + remoteOrder.orderStatus().toLowerCase(Locale.ROOT));
                lockedPayment = paymentRepository.save(lockedPayment);
            }
        }

        return new SyncOutcome(toPaymentResponseDTO(lockedPayment, fetchAttemptsForPayment(lockedPayment.getId())), null);
    }

    private Payment handleSuccessLocked(
            Order lockedOrder,
            Payment lockedPayment,
            GatewayPaymentAttemptData attemptData,
            User actor,
            String sourceLabel) {
        if ("PAID".equalsIgnoreCase(lockedPayment.getStatus())
                && attemptData.gatewayPaymentId().equals(lockedPayment.getGatewayPaymentId())) {
            return lockedPayment;
        }

        LocalDateTime now = nowUtc();

        if ("CANCELLED".equalsIgnoreCase(lockedOrder.getStatus())) {
            lockedPayment.setStatus("PAID");
            lockedPayment.setGatewayPaymentId(attemptData.gatewayPaymentId());
            if (lockedPayment.getVerifiedAt() == null) {
                lockedPayment.setVerifiedAt(now);
            }
            lockedPayment.setFailureReason(null);
            lockedPayment.setNeedsReconciliation(true);
            lockedPayment.setReconciliationReason(
                    "Payment " + attemptData.gatewayPaymentId()
                            + " succeeded after order cancellation; refund required");
            Payment saved = paymentRepository.save(lockedPayment);

            lockedOrder.setPaymentStatus("PAID_NEEDS_REFUND");
            orderRepository.save(lockedOrder);
            appendOrderHistory(
                    lockedOrder,
                    lockedOrder.getStatus(),
                    lockedOrder.getStatus(),
                    actor,
                    "Late online payment " + attemptData.gatewayPaymentId()
                            + " received via " + sourceLabel + " after cancellation; marked PAID_NEEDS_REFUND");
            return saved;
        }

        boolean duplicateWithinSameSession = "PAID".equalsIgnoreCase(lockedPayment.getStatus())
                && lockedPayment.getGatewayPaymentId() != null
                && !lockedPayment.getGatewayPaymentId().equals(attemptData.gatewayPaymentId());

        boolean duplicateAcrossSessions = paymentRepository.existsByOrderIdAndStatusAndIdNot(
                lockedOrder.getId(), "PAID", lockedPayment.getId())
                || (!"PAID".equalsIgnoreCase(lockedPayment.getStatus())
                        && isOrderPaidOrRefundState(lockedOrder.getPaymentStatus()));

        if (duplicateWithinSameSession || duplicateAcrossSessions) {
            if (!"PAID".equalsIgnoreCase(lockedPayment.getStatus())) {
                lockedPayment.setStatus("PAID");
                lockedPayment.setGatewayPaymentId(attemptData.gatewayPaymentId());
                lockedPayment.setVerifiedAt(now);
                lockedPayment.setFailureReason(null);
            }
            lockedPayment.setNeedsReconciliation(true);
            lockedPayment.setReconciliationReason(
                    "Duplicate successful payment detected (" + attemptData.gatewayPaymentId()
                            + "); refund required");
            Payment saved = paymentRepository.save(lockedPayment);

            lockedOrder.setPaymentStatus("PAID_NEEDS_REFUND");
            orderRepository.save(lockedOrder);
            appendOrderHistory(
                    lockedOrder,
                    lockedOrder.getStatus(),
                    lockedOrder.getStatus(),
                    actor,
                    "Duplicate successful payment " + attemptData.gatewayPaymentId()
                            + " recorded via " + sourceLabel + "; marked PAID_NEEDS_REFUND");
            return saved;
        }

        lockedPayment.setStatus("PAID");
        lockedPayment.setGatewayPaymentId(attemptData.gatewayPaymentId());
        lockedPayment.setVerifiedAt(now);
        lockedPayment.setFailureReason(null);
        Payment saved = paymentRepository.save(lockedPayment);

        lockedOrder.setPaymentStatus("PAID");
        lockedOrder.setPaymentMethod(lockedPayment.getPaymentMethod());
        String previousOrderStatus = lockedOrder.getStatus();
        if ("PENDING".equalsIgnoreCase(previousOrderStatus)) {
            lockedOrder.setStatus("CONFIRMED");
            appendOrderHistory(
                    lockedOrder,
                    previousOrderStatus,
                    "CONFIRMED",
                    actor,
                    "Online payment verified via " + lockedPayment.getPaymentMethod() + " (" + sourceLabel + ")");
        }
        orderRepository.save(lockedOrder);
        publishNotification(OrderLifecycleNotificationEvent.paymentSuccess(lockedOrder, saved.getAmount()));
        return saved;
    }

    private void upsertAttempt(
            Payment payment,
            Order order,
            GatewayPaymentAttemptData data) {
        if (paymentAttemptRepository == null || data.gatewayPaymentId() == null) {
            return;
        }
        Optional<PaymentAttempt> existingOpt =
                paymentAttemptRepository.findByGatewayPaymentId(data.gatewayPaymentId());
        PaymentAttempt attempt = existingOpt.orElseGet(PaymentAttempt::new);
        if (existingOpt.isPresent() && "SUCCESS".equalsIgnoreCase(attempt.getStatus())
                && !"SUCCESS".equalsIgnoreCase(data.status())) {
            return;
        }

        attempt.setPayment(payment);
        attempt.setOrder(order);
        attempt.setGatewayName(payment.getGatewayName() != null ? payment.getGatewayName() : "CASHFREE");
        attempt.setGatewayOrderId(firstNonBlank(data.gatewayOrderId(), payment.getGatewayOrderId()));
        attempt.setGatewayPaymentId(data.gatewayPaymentId());
        attempt.setStatus(data.status() != null ? data.status() : "PENDING");
        attempt.setAmount(data.amount() != null ? data.amount() : payment.getAmount());
        attempt.setCurrency(data.currency() != null ? data.currency() : payment.getCurrency());
        attempt.setPaymentGroup(data.paymentGroup());
        attempt.setPaymentMethodDetails(data.paymentMethodDetails());
        attempt.setBankReference(data.bankReference());
        attempt.setErrorCode(data.errorCode());
        attempt.setErrorDescription(data.errorDescription());
        attempt.setErrorReason(data.errorReason());
        attempt.setErrorSource(data.errorSource());
        attempt.setPaymentMessage(data.paymentMessage());
        attempt.setGatewayPaymentTime(data.paymentTime());
        attempt.setGatewayCompletionTime(data.completionTime());

        try {
            paymentAttemptRepository.saveAndFlush(attempt);
        } catch (DataIntegrityViolationException ex) {
            paymentAttemptRepository.findByGatewayPaymentId(data.gatewayPaymentId()).ifPresent(existing -> {
                if (!"SUCCESS".equalsIgnoreCase(existing.getStatus())) {
                    existing.setStatus(attempt.getStatus());
                    existing.setBankReference(attempt.getBankReference());
                    existing.setErrorCode(attempt.getErrorCode());
                    existing.setErrorDescription(attempt.getErrorDescription());
                    existing.setPaymentMessage(attempt.getPaymentMessage());
                    existing.setGatewayCompletionTime(attempt.getGatewayCompletionTime());
                    paymentAttemptRepository.save(existing);
                }
            });
        }
    }

    private void validateGatewayAmountAndCurrency(Payment payment, GatewayPaymentAttemptData data) {
        if (data.amount() != null && payment.getAmount().compareTo(data.amount()) != 0) {
            payment.setNeedsReconciliation(true);
            payment.setReconciliationReason(
                    "Attempt amount mismatch: expected " + payment.getAmount() + ", got " + data.amount());
            paymentRepository.save(payment);
            throw new PaymentProcessingException(HttpStatus.BAD_REQUEST, "Gateway payment amount mismatch");
        }
        if (data.currency() != null && !payment.getCurrency().equalsIgnoreCase(data.currency())) {
            payment.setNeedsReconciliation(true);
            payment.setReconciliationReason(
                    "Attempt currency mismatch: expected " + payment.getCurrency() + ", got " + data.currency());
            paymentRepository.save(payment);
            throw new PaymentProcessingException(HttpStatus.BAD_REQUEST, "Gateway payment currency mismatch");
        }
    }

    private void ensureGatewayConfigured() {
        String provider = trim(gatewayProperties.getGatewayProvider());
        String keyId = trim(gatewayProperties.getGatewayKeyId());
        String keySecret = trim(gatewayProperties.getGatewayKeySecret());
        if (provider.isBlank() || keyId.isBlank() || keySecret.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Online payment gateway is not configured; supply PAYMENT_GATEWAY_* environment variables or select Cash on Delivery");
        }
    }

    private void validateOnlineMethodDetails(String method, PaymentRequestDTO request) {
        String provider = trim(gatewayProperties.getGatewayProvider()).toUpperCase(Locale.ROOT);
        if (!CashfreePaymentGatewayClient.PROVIDER_CASHFREE.equals(provider)
                && "UPI".equals(method)
                && (request.getUpiId() == null || request.getUpiId().isBlank())
                && (request.getUpiApp() == null || request.getUpiApp().isBlank())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Please provide a UPI ID or select a UPI app");
        }
    }

    private void markPaymentFailed(Payment payment, Order order, String reason) {
        payment.setStatus("FAILED");
        payment.setFailureReason(reason);
        paymentRepository.save(payment);
        if (!isOrderPaidOrRefundState(order.getPaymentStatus())) {
            order.setPaymentStatus("FAILED");
            orderRepository.save(order);
            publishNotification(OrderLifecycleNotificationEvent.paymentFailed(order, payment.getId(), null));
        }
    }

    private void publishNotification(OrderLifecycleNotificationEvent event) {
        if (applicationEventPublisher != null && event != null) {
            applicationEventPublisher.publishEvent(event);
        }
    }

    private void appendOrderHistory(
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

    private boolean isOrderPaidOrRefundState(String paymentStatus) {
        return "PAID".equalsIgnoreCase(paymentStatus)
                || "PAID_NEEDS_REFUND".equalsIgnoreCase(paymentStatus)
                || "REFUND_PENDING".equalsIgnoreCase(paymentStatus);
    }

    private String generateGatewayOrderId(Long orderId) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return "cf_ord_" + orderId + "_" + suffix;
    }

    private String resolveCashfreePaymentMethodsFilter(String method) {
        if ("CARD".equalsIgnoreCase(method)) {
            return "cc,dc";
        }
        if ("UPI".equalsIgnoreCase(method)) {
            return "upi";
        }
        return null;
    }

    private <T> T executeRead(java.util.function.Supplier<T> supplier) {
        if (transactionTemplate == null) {
            return supplier.get();
        }
        return transactionTemplate.execute(status -> {
            status.setRollbackOnly();
            return supplier.get();
        });
    }

    private <T> T executeWrite(java.util.function.Supplier<T> supplier) {
        if (transactionTemplate == null) {
            return supplier.get();
        }
        return transactionTemplate.execute(status -> supplier.get());
    }

    private List<PaymentAttempt> fetchAttemptsForPayment(Long paymentId) {
        if (paymentAttemptRepository == null || paymentId == null) {
            return List.of();
        }
        return paymentAttemptRepository.findByPaymentIdOrderByCreatedAtAsc(paymentId);
    }

    private List<PaymentResponseDTO> mapPaymentsWithAttempts(List<Payment> payments) {
        if (payments.isEmpty()) {
            return List.of();
        }
        Map<Long, List<PaymentAttempt>> attemptsByPaymentId = new LinkedHashMap<>();
        if (paymentAttemptRepository != null) {
            List<Long> paymentIds = payments.stream().map(Payment::getId).toList();
            for (PaymentAttempt attempt : paymentAttemptRepository.findByPaymentIdInOrderByCreatedAtAsc(paymentIds)) {
                attemptsByPaymentId
                        .computeIfAbsent(attempt.getPayment().getId(), ignored -> new ArrayList<>())
                        .add(attempt);
            }
        }
        return payments.stream()
                .map(p -> toPaymentResponseDTO(p, attemptsByPaymentId.getOrDefault(p.getId(), List.of())))
                .toList();
    }

    public static String computeHmacSha256Hex(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secretKey = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(secretKey);
            byte[] hash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", ex);
        }
    }

    private boolean verifyHmacSha256(String payload, String secret, String providedHex) {
        String expectedHex = computeHmacSha256Hex(payload, secret);
        byte[] expectedBytes = expectedHex.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        byte[] providedBytes = providedHex.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedBytes, providedBytes);
    }

    public PaymentResponseDTO toPaymentResponseDTO(Payment payment) {
        return toPaymentResponseDTO(payment, fetchAttemptsForPayment(payment.getId()));
    }

    public PaymentResponseDTO toPaymentResponseDTO(Payment payment, List<PaymentAttempt> attempts) {
        PaymentResponseDTO dto = new PaymentResponseDTO();
        dto.setId(payment.getId());
        dto.setOrderId(payment.getOrder() != null ? payment.getOrder().getId() : null);
        dto.setOrderStatus(payment.getOrder() != null ? payment.getOrder().getStatus() : null);
        dto.setOrderPaymentStatus(payment.getOrder() != null ? payment.getOrder().getPaymentStatus() : null);
        dto.setAmount(payment.getAmount());
        dto.setCurrency(payment.getCurrency());
        dto.setEnvironment(payment.getEnvironment());
        dto.setPaymentMethod(payment.getPaymentMethod());
        dto.setStatus(payment.getStatus());
        dto.setUpiApp(payment.getUpiApp());
        dto.setUpiId(payment.getUpiId());
        dto.setGatewayName(payment.getGatewayName());
        dto.setGatewayOrderId(payment.getGatewayOrderId());
        dto.setGatewayCfOrderId(payment.getGatewayCfOrderId());
        dto.setPaymentSessionId(payment.getPaymentSessionId());
        dto.setSessionExpiresAt(payment.getSessionExpiresAt());
        dto.setGatewayPaymentId(payment.getGatewayPaymentId());
        dto.setVerified("PAID".equalsIgnoreCase(payment.getStatus()));
        dto.setVerifiedAt(payment.getVerifiedAt());
        dto.setNeedsReconciliation(Boolean.TRUE.equals(payment.getNeedsReconciliation()));
        dto.setReconciliationReason(payment.getReconciliationReason());
        dto.setFailureReason(payment.getFailureReason());
        dto.setAttempts(attempts != null ? attempts.stream().map(this::toAttemptResponseDTO).toList() : List.of());
        dto.setCreatedAt(payment.getCreatedAt());
        dto.setUpdatedAt(payment.getUpdatedAt());
        return dto;
    }

    private PaymentAttemptResponseDTO toAttemptResponseDTO(PaymentAttempt attempt) {
        PaymentAttemptResponseDTO dto = new PaymentAttemptResponseDTO();
        dto.setId(attempt.getId());
        dto.setPaymentId(attempt.getPayment() != null ? attempt.getPayment().getId() : null);
        dto.setOrderId(attempt.getOrder() != null ? attempt.getOrder().getId() : null);
        dto.setGatewayName(attempt.getGatewayName());
        dto.setGatewayOrderId(attempt.getGatewayOrderId());
        dto.setGatewayPaymentId(attempt.getGatewayPaymentId());
        dto.setStatus(attempt.getStatus());
        dto.setAmount(attempt.getAmount());
        dto.setCurrency(attempt.getCurrency());
        dto.setPaymentGroup(attempt.getPaymentGroup());
        dto.setPaymentMethodDetails(attempt.getPaymentMethodDetails());
        dto.setBankReference(attempt.getBankReference());
        dto.setErrorCode(attempt.getErrorCode());
        dto.setErrorDescription(attempt.getErrorDescription());
        dto.setErrorReason(attempt.getErrorReason());
        dto.setErrorSource(attempt.getErrorSource());
        dto.setPaymentMessage(attempt.getPaymentMessage());
        dto.setGatewayPaymentTime(attempt.getGatewayPaymentTime());
        dto.setGatewayCompletionTime(attempt.getGatewayCompletionTime());
        dto.setCreatedAt(attempt.getCreatedAt());
        return dto;
    }

    public static String normalizePaymentMethod(String rawMethod) {
        String normalized = rawMethod.trim().toUpperCase(Locale.ROOT);
        if ("CASH ON DELIVERY".equals(normalized) || "COD".equals(normalized)) {
            return "COD";
        }
        if ("CARD".equals(normalized)) {
            return "CARD";
        }
        return "UPI";
    }

    private String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String trim(String value) {
        return value != null ? value.trim() : "";
    }

    private String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return null;
    }

    private boolean isReservationStatus(String status) {
        if (status == null) {
            return false;
        }
        return "INITIATING".equalsIgnoreCase(status)
                || "INITIATING_AMBIGUOUS".equalsIgnoreCase(status)
                || "INITIATING_RETRYABLE".equalsIgnoreCase(status);
    }

    private boolean isFencedOwner(
            Payment reservation,
            String expectedGatewayOrderId,
            LocalDateTime expectedLeaseExpiry) {
        if (reservation == null
                || !isReservationStatus(reservation.getStatus())
                || !expectedGatewayOrderId.equals(reservation.getGatewayOrderId())) {
            return false;
        }
        LocalDateTime actual = reservation.getSessionExpiresAt() != null
                ? reservation.getSessionExpiresAt().truncatedTo(ChronoUnit.MILLIS)
                : null;
        LocalDateTime expected = expectedLeaseExpiry != null
                ? expectedLeaseExpiry.truncatedTo(ChronoUnit.MILLIS)
                : null;
        return actual != null && actual.equals(expected);
    }

    private LocalDateTime nextMonotonicLeaseExpiry(LocalDateTime now, long leaseSeconds, LocalDateTime priorLease) {
        LocalDateTime candidate = now.plusSeconds(leaseSeconds).truncatedTo(ChronoUnit.MILLIS);
        if (priorLease != null) {
            LocalDateTime minNext = priorLease.truncatedTo(ChronoUnit.MILLIS).plus(1, ChronoUnit.MILLIS);
            if (!candidate.isAfter(minNext)) {
                candidate = minNext;
            }
        }
        return candidate;
    }

    private static LocalDateTime nowUtc() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private LocalDateTime expiredLeaseTimestamp() {
        return nowUtc().truncatedTo(ChronoUnit.MILLIS).minusSeconds(1);
    }

    private OffsetDateTime computeFrozenOrderExpiry(LocalDateTime createdAt, int expiryMinutes) {
        LocalDateTime base = createdAt != null
                ? createdAt.truncatedTo(ChronoUnit.SECONDS)
                : nowUtc().truncatedTo(ChronoUnit.SECONDS);
        return base.atOffset(ZoneOffset.UTC)
                .plusMinutes(expiryMinutes)
                .truncatedTo(ChronoUnit.SECONDS);
    }

    private GatewayCreateOrderRequest buildCreateOrderRequest(
            String gatewayOrderId,
            OffsetDateTime frozenExpiryTime,
            InitiationContext context,
            PaymentRequestDTO request) {
        // Use server-configured defaultReturnUrl so retries without extra schema state always emit an identical payload.
        String returnUrl = trimOrNull(gatewayProperties.getCashfree().getDefaultReturnUrl());
        String notifyUrl = trimOrNull(gatewayProperties.getCashfree().getDefaultNotifyUrl());
        return new GatewayCreateOrderRequest(
                gatewayOrderId,
                context.orderAmount(),
                "INR",
                "cust_" + context.customerId(),
                context.customerName(),
                context.customerEmail(),
                context.customerPhone(),
                returnUrl,
                notifyUrl,
                resolveCashfreePaymentMethodsFilter(context.method()),
                frozenExpiryTime,
                "Fresh.in Order " + context.orderNumber());
    }

    private String validateRecoveredOrderMetadata(Order order, Payment reservation, GatewayOrderStatus remoteOrder) {
        String statusUpper = remoteOrder.orderStatus() != null
                ? remoteOrder.orderStatus().trim().toUpperCase(Locale.ROOT)
                : "";
        boolean requiresFinancialMetadata = "ACTIVE".equals(statusUpper) || "PAID".equals(statusUpper);

        String remoteOrderId = trimOrNull(remoteOrder.gatewayOrderId());
        if (remoteOrderId == null) {
            if (requiresFinancialMetadata) {
                return "Recovered gateway order is missing order_id";
            }
        } else if (!reservation.getGatewayOrderId().equals(remoteOrderId)) {
            return "Recovered gateway order ID mismatch: expected "
                    + reservation.getGatewayOrderId() + ", got " + remoteOrderId;
        }

        if (remoteOrder.orderAmount() == null) {
            if (requiresFinancialMetadata) {
                return "Recovered gateway order is missing valid order_amount";
            }
        } else if (order.getTotalAmount().compareTo(remoteOrder.orderAmount()) != 0) {
            return "Recovered gateway order amount mismatch: expected "
                    + order.getTotalAmount() + ", got " + remoteOrder.orderAmount();
        }

        String remoteCurrency = trimOrNull(remoteOrder.orderCurrency());
        if (remoteCurrency == null) {
            if (requiresFinancialMetadata) {
                return "Recovered gateway order is missing valid order_currency";
            }
        } else if (!reservation.getCurrency().equalsIgnoreCase(remoteCurrency)) {
            return "Recovered gateway order currency mismatch: expected "
                    + reservation.getCurrency() + ", got " + remoteCurrency;
        }
        return null;
    }

    private boolean isNotFoundError(PaymentProcessingException ex) {
        return ex.getUpstreamStatusCode() != null && ex.getUpstreamStatusCode() == 404;
    }

    private boolean isDuplicateOrderConflict(PaymentProcessingException ex) {
        return ex.getUpstreamStatusCode() != null && ex.getUpstreamStatusCode() == 409;
    }

    private boolean isRateLimitError(PaymentProcessingException ex) {
        return ex.getUpstreamStatusCode() != null && ex.getUpstreamStatusCode() == 429;
    }

    private boolean isDefinitePreCreationRejection(PaymentProcessingException ex) {
        if (ex.getStatus() == HttpStatus.SERVICE_UNAVAILABLE) {
            return true;
        }
        Integer upstream = ex.getUpstreamStatusCode();
        return upstream != null && (upstream == 400 || upstream == 401 || upstream == 403);
    }

    private void sleepQuietly(long millis, String interruptedMessage) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new PaymentProcessingException(HttpStatus.SERVICE_UNAVAILABLE, interruptedMessage);
        }
    }

    private String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }

    private enum InitiationStepType {
        DONE,
        WAIT_INFLIGHT,
        CHECK_EXISTING,
        CLAIMED,
        RECOVER_RESERVATION
    }

    private record RemoteProbeOutcome(
            GatewayOrderStatus remoteOrder,
            PaymentProcessingException error) {
    }

    private record WriteOutcome(
            PaymentResponseDTO response,
            RuntimeException failure) {

        static WriteOutcome ok(PaymentResponseDTO response) {
            return new WriteOutcome(response, null);
        }

        static WriteOutcome fail(RuntimeException failure) {
            return new WriteOutcome(null, failure);
        }
    }

    private record InitiationStep(
            InitiationStepType type,
            PaymentResponseDTO response,
            PaymentCandidate candidate,
            Long reservationPaymentId,
            String claimedGatewayOrderId,
            LocalDateTime expectedLeaseExpiry,
            String priorReservationStatus,
            OffsetDateTime frozenOrderExpiryTime,
            String requestedMethod,
            InitiationContext context,
            PaymentGatewayClient client) {

        static InitiationStep done(PaymentResponseDTO response) {
            return new InitiationStep(
                    InitiationStepType.DONE, response, null, null, null, null, null, null, null, null, null);
        }

        static InitiationStep waitInFlight() {
            return new InitiationStep(
                    InitiationStepType.WAIT_INFLIGHT, null, null, null, null, null, null, null, null, null, null);
        }

        static InitiationStep checkExisting(PaymentCandidate candidate, PaymentGatewayClient client) {
            return new InitiationStep(
                    InitiationStepType.CHECK_EXISTING, null, candidate, null, null, null, null, null, null, null, client);
        }

        static InitiationStep claimed(
                Long reservationPaymentId,
                String claimedGatewayOrderId,
                LocalDateTime expectedLeaseExpiry,
                OffsetDateTime frozenOrderExpiryTime,
                InitiationContext context,
                PaymentGatewayClient client) {
            return new InitiationStep(
                    InitiationStepType.CLAIMED,
                    null,
                    null,
                    reservationPaymentId,
                    claimedGatewayOrderId,
                    expectedLeaseExpiry,
                    null,
                    frozenOrderExpiryTime,
                    context.method(),
                    context,
                    client);
        }

        static InitiationStep recoverReservation(
                Long reservationPaymentId,
                String claimedGatewayOrderId,
                LocalDateTime expectedLeaseExpiry,
                String priorReservationStatus,
                OffsetDateTime frozenOrderExpiryTime,
                String requestedMethod,
                InitiationContext context,
                PaymentGatewayClient client) {
            return new InitiationStep(
                    InitiationStepType.RECOVER_RESERVATION,
                    null,
                    null,
                    reservationPaymentId,
                    claimedGatewayOrderId,
                    expectedLeaseExpiry,
                    priorReservationStatus,
                    frozenOrderExpiryTime,
                    requestedMethod,
                    context,
                    client);
        }
    }

    private record PaymentCandidate(
            Long paymentId,
            Long orderId,
            String paymentMethod,
            String status,
            String gatewayName,
            String gatewayOrderId,
            LocalDateTime sessionExpiresAt) {
    }

    private record SyncOutcome(
            PaymentResponseDTO response,
            String errorMessage) {
    }

    private record InitiationContext(
            Long orderId,
            String orderNumber,
            BigDecimal orderAmount,
            String method,
            Long customerId,
            String customerName,
            String customerEmail,
            String customerPhone,
            PaymentCandidate latestGatewayPayment) {
    }

    private record VerificationPrecheck(
            Long paymentId,
            Long orderId,
            String gatewayName,
            String gatewayOrderId,
            String currentStatus) {
    }
}
