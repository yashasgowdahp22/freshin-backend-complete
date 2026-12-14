package com.freshin.backend.notification;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Dispatches notification workflows strictly after the originating business transaction commits.
 */
@Component
public class NotificationEventListener {

    private final NotificationDispatcher notificationDispatcher;

    public NotificationEventListener(NotificationDispatcher notificationDispatcher) {
        this.notificationDispatcher = notificationDispatcher;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderLifecycleNotification(OrderLifecycleNotificationEvent event) {
        notificationDispatcher.processLifecycleEvent(event);
    }
}
