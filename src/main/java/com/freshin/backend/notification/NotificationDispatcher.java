package com.freshin.backend.notification;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.freshin.backend.config.NotificationProperties;
import com.freshin.backend.entity.CustomerNotificationPreference;
import com.freshin.backend.entity.Notification;
import com.freshin.backend.entity.NotificationChannel;
import com.freshin.backend.entity.NotificationDelivery;
import com.freshin.backend.entity.NotificationDeliveryStatus;
import com.freshin.backend.entity.NotificationType;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.User;
import com.freshin.backend.repository.CustomerNotificationPreferenceRepository;
import com.freshin.backend.repository.NotificationDeliveryRepository;
import com.freshin.backend.repository.NotificationRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.UserRepository;

/**
 * Coordinates durable, deduplicated multi-channel notification persistence, atomic claiming, external dispatch, and retries.
 */
@Service
public class NotificationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);
    private static final List<NotificationChannel> EXTERNAL_CHANNELS = List.of(
            NotificationChannel.SMS, NotificationChannel.WHATSAPP);

    private final NotificationRepository notificationRepository;
    private final NotificationDeliveryRepository deliveryRepository;
    private final CustomerNotificationPreferenceRepository preferenceRepository;
    private final UserRepository userRepository;
    private final OrderRepository orderRepository;
    private final NotificationProperties properties;
    private final List<SmsProviderClient> smsProviders;
    private final List<WhatsAppProviderClient> whatsAppProviders;
    private final Executor notificationTaskExecutor;
    private final TransactionTemplate requiresNewTx;
    private final TransactionTemplate readOnlyTx;

    public NotificationDispatcher(
            NotificationRepository notificationRepository,
            NotificationDeliveryRepository deliveryRepository,
            CustomerNotificationPreferenceRepository preferenceRepository,
            UserRepository userRepository,
            OrderRepository orderRepository,
            NotificationProperties properties,
            List<SmsProviderClient> smsProviders,
            List<WhatsAppProviderClient> whatsAppProviders,
            @Qualifier("notificationTaskExecutor") Executor notificationTaskExecutor,
            PlatformTransactionManager transactionManager) {
        this.notificationRepository = notificationRepository;
        this.deliveryRepository = deliveryRepository;
        this.preferenceRepository = preferenceRepository;
        this.userRepository = userRepository;
        this.orderRepository = orderRepository;
        this.properties = properties;
        this.smsProviders = smsProviders != null ? smsProviders : List.of();
        this.whatsAppProviders = whatsAppProviders != null ? whatsAppProviders : List.of();
        this.notificationTaskExecutor = notificationTaskExecutor;

        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readOnlyTx.setReadOnly(true);
    }

    public void processLifecycleEvent(OrderLifecycleNotificationEvent event) {
        if (event == null || event.eventKey() == null || event.userId() == null) {
            return;
        }
        List<PreparedOutboundDispatch> outboundQueue;
        try {
            outboundQueue = requiresNewTx.execute(status -> prepareChannels(event));
        } catch (DataIntegrityViolationException ex) {
            log.info("Duplicate notification event ignored cleanly: eventKey={}", event.eventKey());
            return;
        } catch (RuntimeException ex) {
            log.warn("Failed preparing notification records for eventKey={}: {}",
                    event.eventKey(), ex.getMessage());
            return;
        }

        if (outboundQueue == null || outboundQueue.isEmpty()) {
            return;
        }
        for (PreparedOutboundDispatch item : outboundQueue) {
            if (properties.isAsyncDispatch()) {
                notificationTaskExecutor.execute(() -> dispatchDeliverySafely(
                        item.deliveryId(), item.messageBody(), item.templateParameters(), true));
            } else {
                dispatchDeliverySafely(item.deliveryId(), item.messageBody(), item.templateParameters(), true);
            }
        }
    }

    /**
     * Finalizes exhausted expired worker leases and atomically claims due retryable/stale-QUEUED deliveries.
     */
    public int retryDueDeliveries() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime staleQueuedCutoff = resolveStaleQueuedCutoff(now);

        requiresNewTx.executeWithoutResult(status -> deliveryRepository.finalizeExpiredExhaustedClaims(now));

        List<Long> dueIds = readOnlyTx.execute(status -> deliveryRepository.findRetryableDeliveryIds(
                EXTERNAL_CHANNELS, now, staleQueuedCutoff));
        if (dueIds == null || dueIds.isEmpty()) {
            return 0;
        }
        int processed = 0;
        for (Long deliveryId : dueIds) {
            if (dispatchDeliverySafely(deliveryId, null, null, false)) {
                processed++;
            }
        }
        return processed;
    }

    public boolean dispatchDeliverySafely(
            Long deliveryId,
            String messageOverride,
            List<String> templateParamsOverride) {
        return dispatchDeliverySafely(deliveryId, messageOverride, templateParamsOverride, true);
    }

    public boolean dispatchDeliverySafely(
            Long deliveryId,
            String messageOverride,
            List<String> templateParamsOverride,
            boolean allowFreshQueued) {
        DispatchContext ctx = null;
        try {
            ctx = requiresNewTx.execute(status -> tryClaimAndLoadContext(
                    deliveryId, allowFreshQueued, messageOverride, templateParamsOverride));
            if (ctx == null) {
                return false;
            }

            ChannelDeliveryOutcome outcome;
            if (ctx.channel() == NotificationChannel.SMS) {
                outcome = invokeSmsProvider(ctx);
            } else if (ctx.channel() == NotificationChannel.WHATSAPP) {
                outcome = invokeWhatsAppProvider(ctx);
            } else {
                return false;
            }

            int claimedAttemptCount = ctx.claimedAttemptCount();
            requiresNewTx.executeWithoutResult(
                    status -> applyOutcomeForClaim(deliveryId, claimedAttemptCount, outcome));
            return true;
        } catch (RuntimeException ex) {
            log.warn("Notification dispatch failed cleanly without impacting order state deliveryId={}: {}",
                    deliveryId, ex.getClass().getSimpleName());
            if (ctx != null) {
                int claimedAttemptCount = ctx.claimedAttemptCount();
                try {
                    requiresNewTx.executeWithoutResult(status -> applyOutcomeForClaim(
                            deliveryId,
                            claimedAttemptCount,
                            ChannelDeliveryOutcome.temporaryFailure(null, "Unexpected notification dispatch failure")));
                } catch (RuntimeException ignored) {
                    // Preserve fault isolation
                }
            }
            return false;
        }
    }

    private List<PreparedOutboundDispatch> prepareChannels(OrderLifecycleNotificationEvent event) {
        User user = userRepository.findById(event.userId()).orElse(null);
        if (user == null) {
            return List.of();
        }
        Order order = event.orderId() != null
                ? orderRepository.findById(event.orderId()).orElse(null)
                : null;
        CustomerNotificationPreference pref = preferenceRepository.findByUserId(user.getId()).orElse(null);

        boolean customerInApp = pref == null || pref.isInAppEnabled();
        boolean customerSms = pref != null && pref.isSmsEnabled();
        boolean customerWhatsapp = pref != null && pref.isWhatsappEnabled();
        boolean validMobile = MobileNumberUtils.isValidMobile(user.getMobile(), properties.getDefaultCountryCode());

        Notification savedNotification = notificationRepository.findByEventKey(event.eventKey()).orElse(null);
        if (!deliveryRepository.existsByEventKeyAndChannel(event.eventKey(), NotificationChannel.IN_APP)) {
            if (properties.getInApp().isEnabled() && customerInApp) {
                if (savedNotification == null) {
                    Notification notif = new Notification();
                    notif.setUser(user);
                    notif.setOrder(order);
                    notif.setEventKey(event.eventKey());
                    notif.setType(event.type());
                    notif.setTitle(truncate(event.title(), 160));
                    notif.setMessage(truncate(event.message(), 500));
                    notif.setRead(false);
                    savedNotification = notificationRepository.saveAndFlush(notif);
                }
                NotificationDelivery inAppDelivery = buildBaseDelivery(
                        savedNotification, user, order, event, NotificationChannel.IN_APP);
                inAppDelivery.setDeliveryStatus(NotificationDeliveryStatus.DELIVERED);
                inAppDelivery.setProviderName("IN_APP_DB");
                inAppDelivery.setAttemptCount(1);
                inAppDelivery.setMaxAttempts(1);
                inAppDelivery.setLastAttemptAt(LocalDateTime.now());
                inAppDelivery.setDeliveredAt(LocalDateTime.now());
                deliveryRepository.saveAndFlush(inAppDelivery);
            } else {
                NotificationDelivery skippedInApp = buildBaseDelivery(
                        savedNotification, user, order, event, NotificationChannel.IN_APP);
                skippedInApp.setDeliveryStatus(NotificationDeliveryStatus.SKIPPED_DISABLED);
                skippedInApp.setProviderName("IN_APP_DB");
                skippedInApp.setMaxAttempts(1);
                skippedInApp.setFailureReason(!properties.getInApp().isEnabled()
                        ? "In-app notifications are disabled in system configuration"
                        : "Customer disabled in-app notifications");
                deliveryRepository.saveAndFlush(skippedInApp);
            }
        }

        List<PreparedOutboundDispatch> outboundQueue = new ArrayList<>();
        int maxAttempts = Math.max(1, properties.getMaxRetries());

        if (!deliveryRepository.existsByEventKeyAndChannel(event.eventKey(), NotificationChannel.SMS)) {
            NotificationDelivery smsDelivery = buildBaseDelivery(
                    savedNotification, user, order, event, NotificationChannel.SMS);
            SmsProviderClient smsProvider = resolveSmsProvider();
            smsDelivery.setProviderName(smsProvider.getProviderName());
            smsDelivery.setMaxAttempts(maxAttempts);

            if (!properties.getSms().isEnabled()) {
                smsDelivery.setDeliveryStatus(NotificationDeliveryStatus.SKIPPED_DISABLED);
                smsDelivery.setFailureReason("SMS channel is disabled in system configuration");
                deliveryRepository.saveAndFlush(smsDelivery);
            } else if (!customerSms) {
                smsDelivery.setDeliveryStatus(NotificationDeliveryStatus.SKIPPED_DISABLED);
                smsDelivery.setFailureReason("Customer has not opted in to SMS notifications");
                deliveryRepository.saveAndFlush(smsDelivery);
            } else if (!validMobile) {
                smsDelivery.setDeliveryStatus(NotificationDeliveryStatus.SKIPPED_NO_MOBILE);
                smsDelivery.setFailureReason("Customer does not have a valid registered mobile number");
                deliveryRepository.saveAndFlush(smsDelivery);
            } else {
                smsDelivery.setDeliveryStatus(NotificationDeliveryStatus.QUEUED);
                NotificationDelivery savedSms = deliveryRepository.saveAndFlush(smsDelivery);
                outboundQueue.add(new PreparedOutboundDispatch(
                        savedSms.getId(), event.message(), event.templateParameters()));
            }
        }

        if (!deliveryRepository.existsByEventKeyAndChannel(event.eventKey(), NotificationChannel.WHATSAPP)) {
            NotificationDelivery waDelivery = buildBaseDelivery(
                    savedNotification, user, order, event, NotificationChannel.WHATSAPP);
            WhatsAppProviderClient waProvider = resolveWhatsAppProvider();
            waDelivery.setProviderName(waProvider.getProviderName());
            waDelivery.setMaxAttempts(maxAttempts);
            String templateName = resolveWhatsAppTemplate(event.type());
            waDelivery.setTemplateName(truncate(templateName, 100));

            if (!properties.getWhatsapp().isEnabled()) {
                waDelivery.setDeliveryStatus(NotificationDeliveryStatus.SKIPPED_DISABLED);
                waDelivery.setFailureReason("WhatsApp channel is disabled in system configuration");
                deliveryRepository.saveAndFlush(waDelivery);
            } else if (!customerWhatsapp) {
                waDelivery.setDeliveryStatus(NotificationDeliveryStatus.SKIPPED_DISABLED);
                waDelivery.setFailureReason("Customer has not opted in to WhatsApp notifications");
                deliveryRepository.saveAndFlush(waDelivery);
            } else if (!validMobile) {
                waDelivery.setDeliveryStatus(NotificationDeliveryStatus.SKIPPED_NO_MOBILE);
                waDelivery.setFailureReason("Customer does not have a valid registered mobile number");
                deliveryRepository.saveAndFlush(waDelivery);
            } else if (templateName == null || templateName.isBlank()) {
                waDelivery.setDeliveryStatus(NotificationDeliveryStatus.PERMANENTLY_FAILED);
                waDelivery.setFailureReason("Approved WhatsApp template name is not configured");
                deliveryRepository.saveAndFlush(waDelivery);
            } else {
                waDelivery.setDeliveryStatus(NotificationDeliveryStatus.QUEUED);
                NotificationDelivery savedWa = deliveryRepository.saveAndFlush(waDelivery);
                outboundQueue.add(new PreparedOutboundDispatch(
                        savedWa.getId(), event.message(), event.templateParameters()));
            }
        }

        return outboundQueue;
    }

    private DispatchContext tryClaimAndLoadContext(
            Long deliveryId,
            boolean allowFreshQueued,
            String messageOverride,
            List<String> templateParamsOverride) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime staleCutoff = resolveStaleQueuedCutoff(now);
        long leaseSeconds = Math.max(5L, properties.getRetry().getClaimLeaseSeconds());
        LocalDateTime leaseExpiresAt = now.plusSeconds(leaseSeconds);

        int claimed = deliveryRepository.claimForDispatch(
                deliveryId, allowFreshQueued, now, staleCutoff, leaseExpiresAt);
        if (claimed == 0) {
            return null;
        }

        NotificationDelivery delivery = deliveryRepository.findByIdWithDetails(deliveryId).orElse(null);
        if (delivery == null) {
            return null;
        }

        User user = delivery.getUser();
        CustomerNotificationPreference pref = preferenceRepository.findByUserId(user.getId()).orElse(null);

        if (delivery.getChannel() == NotificationChannel.SMS) {
            if (!properties.getSms().isEnabled() || pref == null || !pref.isSmsEnabled()) {
                markSkippedAfterClaim(delivery, NotificationDeliveryStatus.SKIPPED_DISABLED,
                        "SMS channel disabled or customer opted out before dispatch");
                return null;
            }
        } else if (delivery.getChannel() == NotificationChannel.WHATSAPP) {
            if (!properties.getWhatsapp().isEnabled() || pref == null || !pref.isWhatsappEnabled()) {
                markSkippedAfterClaim(delivery, NotificationDeliveryStatus.SKIPPED_DISABLED,
                        "WhatsApp channel disabled or customer opted out before dispatch");
                return null;
            }
        } else {
            return null;
        }

        String recipientE164 = MobileNumberUtils.normalizeToE164(
                user.getMobile(), properties.getDefaultCountryCode());
        if (recipientE164 == null) {
            markSkippedAfterClaim(delivery, NotificationDeliveryStatus.SKIPPED_NO_MOBILE,
                    "Customer does not have a valid registered mobile number");
            return null;
        }

        String resolvedMessage = (messageOverride != null && !messageOverride.isBlank())
                ? messageOverride
                : (delivery.getNotification() != null
                        ? delivery.getNotification().getMessage()
                        : buildFallbackMessage(delivery));

        List<String> resolvedParams = (templateParamsOverride != null && !templateParamsOverride.isEmpty())
                ? templateParamsOverride
                : buildFallbackTemplateParameters(delivery, user);

        String templateName = (delivery.getTemplateName() != null && !delivery.getTemplateName().isBlank())
                ? delivery.getTemplateName()
                : resolveWhatsAppTemplate(delivery.getNotificationType());

        return new DispatchContext(
                delivery.getId(),
                delivery.getAttemptCount(),
                delivery.getChannel(),
                delivery.getEventKey(),
                delivery.getNotificationType(),
                recipientE164,
                resolvedMessage,
                templateName,
                properties.getWhatsapp().getTemplateLanguage(),
                resolvedParams);
    }

    private void markSkippedAfterClaim(
            NotificationDelivery delivery,
            NotificationDeliveryStatus skipStatus,
            String reason) {
        delivery.setDeliveryStatus(skipStatus);
        delivery.setAttemptCount(Math.max(0, delivery.getAttemptCount() - 1));
        delivery.setFailureReason(truncate(reason, 500));
        delivery.setNextRetryAt(null);
        deliveryRepository.save(delivery);
    }

    private ChannelDeliveryOutcome invokeSmsProvider(DispatchContext ctx) {
        SmsProviderClient provider = resolveSmsProvider();
        try {
            return provider.sendSms(new SmsProviderClient.SmsMessageRequest(
                    ctx.deliveryId(),
                    ctx.eventKey(),
                    ctx.notificationType(),
                    ctx.recipientE164(),
                    ctx.messageBody()));
        } catch (RuntimeException ex) {
            return ChannelDeliveryOutcome.temporaryFailure(
                    provider.getProviderName(), "SMS provider call threw unexpected error");
        }
    }

    private ChannelDeliveryOutcome invokeWhatsAppProvider(DispatchContext ctx) {
        WhatsAppProviderClient provider = resolveWhatsAppProvider();
        try {
            return provider.sendTemplateMessage(new WhatsAppProviderClient.WhatsAppTemplateRequest(
                    ctx.deliveryId(),
                    ctx.eventKey(),
                    ctx.notificationType(),
                    ctx.recipientE164(),
                    ctx.templateName(),
                    ctx.languageCode(),
                    ctx.templateParameters()));
        } catch (RuntimeException ex) {
            return ChannelDeliveryOutcome.temporaryFailure(
                    provider.getProviderName(), "WhatsApp provider call threw unexpected error");
        }
    }

    private void applyOutcomeForClaim(
            Long deliveryId,
            int claimedAttemptCount,
            ChannelDeliveryOutcome outcome) {
        if (outcome == null) {
            return;
        }
        NotificationDelivery delivery = deliveryRepository.findById(deliveryId).orElse(null);
        if (delivery == null) {
            return;
        }
        // Only apply if this worker still holds the exact claimed attempt (stale workers never overwrite newer state)
        if (delivery.getDeliveryStatus() != NotificationDeliveryStatus.DISPATCHING
                || delivery.getAttemptCount() != claimedAttemptCount) {
            return;
        }

        if (outcome.providerName() != null && !outcome.providerName().isBlank()) {
            delivery.setProviderName(outcome.providerName());
        }

        LocalDateTime now = LocalDateTime.now();
        if (outcome.status() == NotificationDeliveryStatus.SKIPPED_DISABLED
                || outcome.status() == NotificationDeliveryStatus.SKIPPED_NO_MOBILE) {
            delivery.setDeliveryStatus(outcome.status());
            delivery.setAttemptCount(Math.max(0, delivery.getAttemptCount() - 1));
            delivery.setFailureReason(truncate(outcome.failureReason(), 500));
            delivery.setNextRetryAt(null);
            deliveryRepository.save(delivery);
            return;
        }

        delivery.setLastAttemptAt(now);

        if (outcome.status() == NotificationDeliveryStatus.ACCEPTED
                || outcome.status() == NotificationDeliveryStatus.DELIVERED) {
            delivery.setDeliveryStatus(outcome.status());
            delivery.setProviderReferenceId(truncate(outcome.providerReferenceId(), 150));
            delivery.setFailureReason(null);
            delivery.setNextRetryAt(null);
            if (outcome.status() == NotificationDeliveryStatus.DELIVERED) {
                delivery.setDeliveredAt(now);
            }
        } else if (outcome.retryable() && claimedAttemptCount < delivery.getMaxAttempts()) {
            long baseDelay = Math.max(1L, properties.getInitialRetryDelaySeconds());
            int multiplier = Math.max(1, properties.getRetryBackoffMultiplier());
            long delaySeconds = baseDelay * (long) Math.pow(multiplier, Math.max(0, claimedAttemptCount - 1));
            delivery.setDeliveryStatus(NotificationDeliveryStatus.FAILED);
            delivery.setFailureReason(truncate(outcome.failureReason(), 500));
            delivery.setNextRetryAt(now.plusSeconds(delaySeconds));
        } else {
            delivery.setDeliveryStatus(NotificationDeliveryStatus.PERMANENTLY_FAILED);
            delivery.setFailureReason(truncate(outcome.failureReason(), 500));
            delivery.setNextRetryAt(null);
        }
        deliveryRepository.save(delivery);
    }

    private LocalDateTime resolveStaleQueuedCutoff(LocalDateTime now) {
        long staleSeconds = Math.max(1L, properties.getRetry().getStaleQueuedSeconds());
        return now.minusSeconds(staleSeconds);
    }

    private NotificationDelivery buildBaseDelivery(
            Notification notification,
            User user,
            Order order,
            OrderLifecycleNotificationEvent event,
            NotificationChannel channel) {
        NotificationDelivery delivery = new NotificationDelivery();
        delivery.setNotification(notification);
        delivery.setUser(user);
        delivery.setOrder(order);
        delivery.setEventKey(event.eventKey());
        delivery.setNotificationType(event.type());
        delivery.setChannel(channel);
        return delivery;
    }

    private SmsProviderClient resolveSmsProvider() {
        String configured = properties.getSms().getProvider();
        return smsProviders.stream()
                .filter(client -> client.supports(configured))
                .findFirst()
                .orElseGet(() -> smsProviders.stream()
                        .filter(client -> MockSmsProviderClient.PROVIDER_NAME.equals(client.getProviderName()))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("No SmsProviderClient available")));
    }

    private WhatsAppProviderClient resolveWhatsAppProvider() {
        String configured = properties.getWhatsapp().getProvider();
        return whatsAppProviders.stream()
                .filter(client -> client.supports(configured))
                .findFirst()
                .orElseGet(() -> whatsAppProviders.stream()
                        .filter(client -> MockWhatsAppProviderClient.PROVIDER_NAME.equals(client.getProviderName()))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("No WhatsAppProviderClient available")));
    }

    private String resolveWhatsAppTemplate(NotificationType type) {
        NotificationProperties.TemplatesConfig templates = properties.getWhatsapp().getTemplates();
        return switch (type) {
            case ORDER_PLACED -> templates.getOrderPlaced();
            case PAYMENT_SUCCESS -> templates.getPaymentSuccess();
            case PAYMENT_FAILED -> templates.getPaymentFailed();
            case ORDER_DISPATCHED -> templates.getOrderDispatched();
            case ORDER_DELIVERED -> templates.getOrderDelivered();
            case ORDER_CANCELLED -> templates.getOrderCancelled();
        };
    }

    private String buildFallbackMessage(NotificationDelivery delivery) {
        String orderRef = delivery.getOrder() != null ? delivery.getOrder().getOrderNumber() : "your order";
        return "Fresh.in update for " + orderRef + " (" + delivery.getNotificationType().name() + ").";
    }

    private List<String> buildFallbackTemplateParameters(NotificationDelivery delivery, User user) {
        String firstName = extractFirstName(user.getFullName());
        String orderRef = delivery.getOrder() != null ? delivery.getOrder().getOrderNumber() : "";
        return orderRef.isBlank() ? List.of(firstName) : List.of(firstName, orderRef);
    }

    private String extractFirstName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return "Customer";
        }
        return fullName.trim().split("\\s+")[0];
    }

    private String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }

    private record PreparedOutboundDispatch(
            Long deliveryId,
            String messageBody,
            List<String> templateParameters) {
    }

    private record DispatchContext(
            Long deliveryId,
            int claimedAttemptCount,
            NotificationChannel channel,
            String eventKey,
            NotificationType notificationType,
            String recipientE164,
            String messageBody,
            String templateName,
            String languageCode,
            List<String> templateParameters) {
    }
}
