package com.freshin.backend.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Property-controlled background scheduler that invokes due notification retries and stale queue recovery.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(prefix = "app.notifications.retry", name = "scheduler-enabled", havingValue = "true")
public class NotificationRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(NotificationRetryScheduler.class);

    private final NotificationDispatcher notificationDispatcher;

    public NotificationRetryScheduler(NotificationDispatcher notificationDispatcher) {
        this.notificationDispatcher = notificationDispatcher;
    }

    @Scheduled(
            fixedDelayString = "${app.notifications.retry.fixed-delay-ms:30000}",
            initialDelayString = "${app.notifications.retry.initial-delay-ms:15000}"
    )
    public void runScheduledRetries() {
        try {
            int processed = notificationDispatcher.retryDueDeliveries();
            if (processed > 0) {
                log.info("Notification retry scheduler processed {} delivery attempt(s)", processed);
            }
        } catch (RuntimeException ex) {
            log.warn("Notification retry scheduler cycle failed safely: {}", ex.getClass().getSimpleName());
        }
    }
}
