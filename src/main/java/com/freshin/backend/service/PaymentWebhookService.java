package com.freshin.backend.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.freshin.backend.dto.responseDTO.PaymentWebhookEventResponseDTO;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.Payment;
import com.freshin.backend.entity.PaymentWebhookEvent;
import com.freshin.backend.exception.PaymentProcessingException;
import com.freshin.backend.payment.gateway.CashfreePaymentGatewayClient;
import com.freshin.backend.payment.gateway.PaymentGatewayClient;
import com.freshin.backend.payment.gateway.PaymentGatewayClient.GatewayWebhookNotification;
import com.freshin.backend.payment.gateway.PaymentGatewayProperties;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.PaymentRepository;
import com.freshin.backend.repository.PaymentWebhookEventRepository;

/**
 * Verifies, claims, deduplicates, recovers, and applies inbound Cashfree webhook events.
 */
@Service
public class PaymentWebhookService {

    private static final Logger log = LoggerFactory.getLogger(PaymentWebhookService.class);

    private final PaymentWebhookEventRepository webhookEventRepository;
    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final PaymentService paymentService;
    private final PaymentGatewayProperties gatewayProperties;
    private final Map<String, PaymentGatewayClient> gatewayClients;
    private final TransactionTemplate transactionTemplate;
    private final TransactionTemplate requiresNewReadOnlyTx;

    public PaymentWebhookService(
            PaymentWebhookEventRepository webhookEventRepository,
            PaymentRepository paymentRepository,
            OrderRepository orderRepository,
            PaymentService paymentService,
            PaymentGatewayProperties gatewayProperties,
            List<PaymentGatewayClient> clients,
            TransactionTemplate transactionTemplate) {
        this.webhookEventRepository = webhookEventRepository;
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
        this.paymentService = paymentService;
        this.gatewayProperties = gatewayProperties;
        Map<String, PaymentGatewayClient> map = new LinkedHashMap<>();
        if (clients != null) {
            for (PaymentGatewayClient client : clients) {
                map.put(client.getProviderName().toUpperCase(Locale.ROOT), client);
            }
        }
        this.gatewayClients = Map.copyOf(map);
        this.transactionTemplate = transactionTemplate;
        if (transactionTemplate != null && transactionTemplate.getTransactionManager() != null) {
            TransactionTemplate readTx = new TransactionTemplate(transactionTemplate.getTransactionManager());
            readTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            readTx.setReadOnly(true);
            this.requiresNewReadOnlyTx = readTx;
        } else {
            this.requiresNewReadOnlyTx = transactionTemplate;
        }
    }

    public Map<String, Object> handleCashfreeWebhook(String rawBody, Map<String, String> headers) {
        PaymentGatewayClient client = gatewayClients.get(CashfreePaymentGatewayClient.PROVIDER_CASHFREE);
        if (client == null) {
            throw new PaymentProcessingException(HttpStatus.SERVICE_UNAVAILABLE, "Cashfree gateway adapter unavailable");
        }

        if (!client.verifyWebhookSignature(rawBody, headers)) {
            log.warn("Rejected Cashfree webhook due to invalid or missing signature");
            throw new PaymentProcessingException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature");
        }

        GatewayWebhookNotification notification = client.parseWebhook(rawBody, headers);
        String payloadHash = CashfreePaymentGatewayClient.sha256Hex(rawBody);

        ClaimResult claim = claimOrRecoverEvent(notification, payloadHash);
        if (claim.type() == ClaimType.ALREADY_PROCESSED) {
            log.info("Duplicate Cashfree webhook event ignored cleanly: eventId={}", notification.eventId());
            return buildAckResponse("DUPLICATE_IGNORED", notification);
        }
        if (claim.type() == ClaimType.IN_PROGRESS) {
            throw new PaymentProcessingException(
                    HttpStatus.CONFLICT,
                    "Webhook event is currently being processed by another delivery");
        }
        if (claim.type() == ClaimType.MISMATCH_ALREADY_RECORDED) {
            throw new PaymentProcessingException(
                    HttpStatus.BAD_REQUEST,
                    claim.detailMessage() != null
                            ? claim.detailMessage()
                            : "Webhook event flagged for amount/currency reconciliation");
        }

        Long eventRowId = claim.eventRowId();
        LocalDateTime expectedClaimedAt = claim.claimedAt();
        try {
            ProcessingOutcome outcome = transactionTemplate.execute(
                    status -> processNotificationLocked(eventRowId, expectedClaimedAt, notification));
            if (outcome != null && "RECONCILIATION_REQUIRED".equals(outcome.status())) {
                throw new PaymentProcessingException(HttpStatus.BAD_REQUEST, outcome.detailMessage());
            }
            if (outcome != null && "CLAIM_SUPERSEDED".equals(outcome.status())) {
                throw new PaymentProcessingException(
                        HttpStatus.CONFLICT,
                        "Webhook event claim was superseded by another worker");
            }
            return buildAckResponse(outcome != null ? outcome.status() : "PROCESSED", notification);
        } catch (PaymentProcessingException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("Error processing Cashfree webhook eventId={}: {}", notification.eventId(), ex.getMessage());
            markEventStatusQuietly(eventRowId, expectedClaimedAt, "FAILED", ex.getMessage(), null, null);
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public List<PaymentWebhookEventResponseDTO> getWebhookEvents(String gatewayOrderId) {
        List<PaymentWebhookEvent> events = (gatewayOrderId != null && !gatewayOrderId.isBlank())
                ? webhookEventRepository.findByGatewayOrderIdOrderByCreatedAtDesc(gatewayOrderId.trim())
                : webhookEventRepository.findAllByOrderByCreatedAtDesc();
        return events.stream().map(this::toResponseDTO).toList();
    }

    private ClaimResult claimOrRecoverEvent(GatewayWebhookNotification notification, String payloadHash) {
        Long existingRowId = readExistingEventId(notification.eventId());
        if (existingRowId != null) {
            ClaimResult existingOutcome = transactionTemplate.execute(
                    status -> lockAndClaimExistingEvent(existingRowId));
            if (existingOutcome != null) {
                return existingOutcome;
            }
        }

        try {
            return transactionTemplate.execute(status -> tryInsertClaim(notification, payloadHash));
        } catch (DataIntegrityViolationException ex) {
            // Concurrent first-time insert won the uk_pwe_event_id unique race; look up committed ID and lock by PK cleanly.
            Long winnerId = readExistingEventId(notification.eventId());
            if (winnerId == null) {
                throw ex;
            }
            ClaimResult recovered = transactionTemplate.execute(
                    status -> lockAndClaimExistingEvent(winnerId));
            if (recovered != null) {
                return recovered;
            }
            throw ex;
        }
    }

    private Long readExistingEventId(String eventId) {
        return requiresNewReadOnlyTx.execute(status -> webhookEventRepository.findIdByEventId(eventId).orElse(null));
    }

    private ClaimResult tryInsertClaim(GatewayWebhookNotification notification, String payloadHash) {
        LocalDateTime claimTime = nowUtcMillis();
        PaymentWebhookEvent event = new PaymentWebhookEvent();
        event.setGatewayName(notification.providerName());
        event.setEventId(notification.eventId());
        event.setEventType(notification.eventType());
        event.setGatewayOrderId(notification.gatewayOrderId());
        event.setGatewayPaymentId(notification.gatewayPaymentId());
        event.setWebhookTimestamp(notification.webhookTimestamp());
        event.setSignatureVerified(true);
        event.setProcessingStatus("PROCESSING");
        event.setPayloadHash(payloadHash);
        event.setEventTime(notification.eventTime());
        event.setProcessedAt(claimTime);
        PaymentWebhookEvent saved = webhookEventRepository.saveAndFlush(event);
        return new ClaimResult(ClaimType.CLAIMED, saved.getId(), claimTime, null);
    }

    private ClaimResult lockAndClaimExistingEvent(Long eventRowId) {
        Optional<PaymentWebhookEvent> existingOpt = webhookEventRepository.findByIdForUpdate(eventRowId);
        if (existingOpt.isEmpty()) {
            return null;
        }

        LocalDateTime now = nowUtcMillis();
        PaymentWebhookEvent existing = existingOpt.get();
        String currentStatus = existing.getProcessingStatus() != null
                ? existing.getProcessingStatus().trim().toUpperCase(Locale.ROOT)
                : "";

        if ("PROCESSED".equals(currentStatus) || "IGNORED".equals(currentStatus)) {
            return new ClaimResult(ClaimType.ALREADY_PROCESSED, existing.getId(), null, existing.getErrorMessage());
        }

        if ("RECONCILIATION_REQUIRED".equals(currentStatus)) {
            return new ClaimResult(ClaimType.MISMATCH_ALREADY_RECORDED, existing.getId(), null, existing.getErrorMessage());
        }

        if ("FAILED".equals(currentStatus)) {
            LocalDateTime claimTime = nextMonotonicClaimTime(now, existing.getProcessedAt());
            existing.setProcessingStatus("PROCESSING");
            existing.setErrorMessage(null);
            existing.setProcessedAt(claimTime);
            webhookEventRepository.saveAndFlush(existing);
            return new ClaimResult(ClaimType.CLAIMED, existing.getId(), claimTime, null);
        }

        if ("PROCESSING".equals(currentStatus)) {
            long staleSeconds = Math.max(1L, gatewayProperties.getCashfree().getWebhookProcessingStaleSeconds());
            LocalDateTime claimTime = existing.getProcessedAt() != null
                    ? existing.getProcessedAt()
                    : existing.getCreatedAt();
            if (claimTime != null && claimTime.isBefore(now.minusSeconds(staleSeconds))) {
                log.warn("Recovering stale PROCESSING webhook eventId={}", existing.getEventId());
                LocalDateTime newClaimTime = nextMonotonicClaimTime(now, existing.getProcessedAt());
                existing.setErrorMessage("Recovered stale PROCESSING webhook event");
                existing.setProcessedAt(newClaimTime);
                webhookEventRepository.saveAndFlush(existing);
                return new ClaimResult(ClaimType.CLAIMED, existing.getId(), newClaimTime, null);
            }
            return new ClaimResult(ClaimType.IN_PROGRESS, existing.getId(), null, null);
        }

        LocalDateTime claimTime = nextMonotonicClaimTime(now, existing.getProcessedAt());
        existing.setProcessingStatus("PROCESSING");
        existing.setProcessedAt(claimTime);
        webhookEventRepository.saveAndFlush(existing);
        return new ClaimResult(ClaimType.CLAIMED, existing.getId(), claimTime, null);
    }

    private ProcessingOutcome processNotificationLocked(
            Long eventRowId,
            LocalDateTime expectedClaimedAt,
            GatewayWebhookNotification notification) {
        PaymentWebhookEvent initialSnapshot = webhookEventRepository.findById(eventRowId)
                .orElseThrow(() -> new IllegalStateException("Webhook event row missing"));
        if (!isFencedClaimOwner(initialSnapshot, expectedClaimedAt)) {
            return outcomeForSupersededClaim(initialSnapshot);
        }

        if (notification.gatewayOrderId() == null) {
            PaymentWebhookEvent lockedEvent = webhookEventRepository.findByIdForUpdate(eventRowId)
                    .orElseThrow(() -> new IllegalStateException("Webhook event row missing"));
            if (!isFencedClaimOwner(lockedEvent, expectedClaimedAt)) {
                return outcomeForSupersededClaim(lockedEvent);
            }
            markEventProcessed(lockedEvent, "IGNORED", "Missing gateway order_id in webhook payload", null, null);
            return new ProcessingOutcome("IGNORED", null);
        }

        PaymentRepository.PaymentOrderIds ids = paymentRepository
                .findIdsByGatewayOrderId(notification.gatewayOrderId())
                .orElse(null);
        if (ids == null) {
            PaymentWebhookEvent lockedEvent = webhookEventRepository.findByIdForUpdate(eventRowId)
                    .orElseThrow(() -> new IllegalStateException("Webhook event row missing"));
            if (!isFencedClaimOwner(lockedEvent, expectedClaimedAt)) {
                return outcomeForSupersededClaim(lockedEvent);
            }
            markEventProcessed(lockedEvent, "IGNORED", "No matching payment record for gatewayOrderId", null, null);
            return new ProcessingOutcome("IGNORED", null);
        }
        Long paymentId = ids.getPaymentId();
        Long orderId = ids.getOrderId();

        // Acquire locks in canonical DAG order: Order -> Payment -> PaymentWebhookEvent
        Order lockedOrder = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new PaymentProcessingException(HttpStatus.NOT_FOUND, "Order not found"));
        Payment lockedPayment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new PaymentProcessingException(HttpStatus.NOT_FOUND, "Payment not found"));
        PaymentWebhookEvent lockedEvent = webhookEventRepository.findByIdForUpdate(eventRowId)
                .orElseThrow(() -> new IllegalStateException("Webhook event row missing"));
        if (!isFencedClaimOwner(lockedEvent, expectedClaimedAt)) {
            return outcomeForSupersededClaim(lockedEvent);
        }

        if (notification.attemptData() == null) {
            markEventProcessed(lockedEvent, "IGNORED", "No actionable payment attempt payload", lockedPayment, lockedOrder);
            return new ProcessingOutcome("IGNORED", null);
        }

        try {
            Payment updated = paymentService.applyAttemptOutcomeLocked(
                    lockedOrder,
                    lockedPayment,
                    notification.attemptData(),
                    lockedOrder.getUser(),
                    "CASHFREE_WEBHOOK");

            markEventProcessed(lockedEvent, "PROCESSED", null, updated, lockedOrder);
            return new ProcessingOutcome("PROCESSED", null);
        } catch (PaymentProcessingException mismatchEx) {
            // Preserve both payment.needsReconciliation and webhook event audit inside the committed transaction
            markEventProcessed(
                    lockedEvent,
                    "RECONCILIATION_REQUIRED",
                    mismatchEx.getMessage(),
                    lockedPayment,
                    lockedOrder);
            return new ProcessingOutcome("RECONCILIATION_REQUIRED", mismatchEx.getMessage());
        }
    }

    private ProcessingOutcome outcomeForSupersededClaim(PaymentWebhookEvent current) {
        String statusUpper = current.getProcessingStatus() != null
                ? current.getProcessingStatus().trim().toUpperCase(Locale.ROOT)
                : "";
        if ("PROCESSED".equals(statusUpper) || "IGNORED".equals(statusUpper)) {
            return new ProcessingOutcome("DUPLICATE_IGNORED", null);
        }
        if ("RECONCILIATION_REQUIRED".equals(statusUpper)) {
            return new ProcessingOutcome("RECONCILIATION_REQUIRED", current.getErrorMessage());
        }
        return new ProcessingOutcome("CLAIM_SUPERSEDED", "Webhook event claim was superseded by another worker");
    }

    private boolean isFencedClaimOwner(PaymentWebhookEvent eventRecord, LocalDateTime expectedClaimedAt) {
        if (eventRecord == null || expectedClaimedAt == null) {
            return false;
        }
        if (!"PROCESSING".equalsIgnoreCase(eventRecord.getProcessingStatus())) {
            return false;
        }
        return isSameTimestampMillis(eventRecord.getProcessedAt(), expectedClaimedAt);
    }

    private boolean isSameTimestampMillis(LocalDateTime a, LocalDateTime b) {
        if (a == null || b == null) {
            return false;
        }
        return a.truncatedTo(ChronoUnit.MILLIS).equals(b.truncatedTo(ChronoUnit.MILLIS));
    }

    private LocalDateTime nextMonotonicClaimTime(LocalDateTime nowUtcMillis, LocalDateTime priorProcessedAt) {
        LocalDateTime candidate = nowUtcMillis.truncatedTo(ChronoUnit.MILLIS);
        if (priorProcessedAt != null) {
            LocalDateTime minNext = priorProcessedAt.truncatedTo(ChronoUnit.MILLIS).plus(1, ChronoUnit.MILLIS);
            if (!candidate.isAfter(minNext)) {
                candidate = minNext;
            }
        }
        return candidate;
    }

    private static LocalDateTime nowUtcMillis() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    private void markEventProcessed(
            PaymentWebhookEvent eventRecord,
            String status,
            String errorMessage,
            Payment payment,
            Order order) {
        eventRecord.setProcessingStatus(status);
        eventRecord.setErrorMessage(truncate(errorMessage, 500));
        eventRecord.setPayment(payment);
        eventRecord.setOrder(order);
        eventRecord.setProcessedAt(nowUtcMillis());
        webhookEventRepository.save(eventRecord);
    }

    private void markEventStatusQuietly(
            Long eventRowId,
            LocalDateTime expectedClaimedAt,
            String status,
            String errorMessage,
            Payment payment,
            Order order) {
        try {
            transactionTemplate.executeWithoutResult(tx -> webhookEventRepository.findByIdForUpdate(eventRowId)
                    .filter(ev -> isFencedClaimOwner(ev, expectedClaimedAt))
                    .ifPresent(ev -> markEventProcessed(ev, status, errorMessage, payment, order)));
        } catch (RuntimeException ex) {
            log.warn("Failed to update webhook event status id={}: {}", eventRowId, ex.getMessage());
        }
    }

    private Map<String, Object> buildAckResponse(String status, GatewayWebhookNotification notification) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", status);
        response.put("eventId", notification.eventId());
        response.put("eventType", notification.eventType());
        response.put("gatewayOrderId", notification.gatewayOrderId());
        return response;
    }

    private PaymentWebhookEventResponseDTO toResponseDTO(PaymentWebhookEvent event) {
        PaymentWebhookEventResponseDTO dto = new PaymentWebhookEventResponseDTO();
        dto.setId(event.getId());
        dto.setGatewayName(event.getGatewayName());
        dto.setEventId(event.getEventId());
        dto.setEventType(event.getEventType());
        dto.setGatewayOrderId(event.getGatewayOrderId());
        dto.setGatewayPaymentId(event.getGatewayPaymentId());
        dto.setPaymentId(event.getPayment() != null ? event.getPayment().getId() : null);
        dto.setOrderId(event.getOrder() != null ? event.getOrder().getId() : null);
        dto.setSignatureVerified(Boolean.TRUE.equals(event.getSignatureVerified()));
        dto.setProcessingStatus(event.getProcessingStatus());
        dto.setErrorMessage(event.getErrorMessage());
        dto.setEventTime(event.getEventTime());
        dto.setProcessedAt(event.getProcessedAt());
        dto.setCreatedAt(event.getCreatedAt());
        return dto;
    }

    private String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }

    private enum ClaimType {
        CLAIMED,
        ALREADY_PROCESSED,
        IN_PROGRESS,
        MISMATCH_ALREADY_RECORDED
    }

    private record ClaimResult(
            ClaimType type,
            Long eventRowId,
            LocalDateTime claimedAt,
            String detailMessage) {
    }

    private record ProcessingOutcome(
            String status,
            String detailMessage) {
    }
}
