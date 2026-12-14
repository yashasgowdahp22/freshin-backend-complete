package com.freshin.backend.entity;

/**
 * Transactional notification event categories supported across in-app, SMS, and WhatsApp channels.
 */
public enum NotificationType {
    ORDER_PLACED,
    PAYMENT_SUCCESS,
    PAYMENT_FAILED,
    ORDER_DISPATCHED,
    ORDER_DELIVERED,
    ORDER_CANCELLED
}
