package com.freshin.backend.entity;

/**
 * Explicit delivery lifecycle states distinguishing queued, in-flight claimed, provider-accepted, delivered, skipped, and failed attempts.
 */
public enum NotificationDeliveryStatus {
    PENDING,
    QUEUED,
    DISPATCHING,
    ACCEPTED,
    DELIVERED,
    FAILED,
    PERMANENTLY_FAILED,
    SKIPPED_DISABLED,
    SKIPPED_NO_MOBILE
}
