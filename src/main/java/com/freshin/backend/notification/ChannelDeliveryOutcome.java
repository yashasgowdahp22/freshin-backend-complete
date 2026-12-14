package com.freshin.backend.notification;

import com.freshin.backend.entity.NotificationDeliveryStatus;

/**
 * Provider-neutral delivery result indicating accepted/delivered status and whether failed attempts may retry.
 */
public record ChannelDeliveryOutcome(
        NotificationDeliveryStatus status,
        String providerName,
        String providerReferenceId,
        boolean retryable,
        String failureReason) {

    public static ChannelDeliveryOutcome accepted(String providerName, String providerReferenceId) {
        return new ChannelDeliveryOutcome(
                NotificationDeliveryStatus.ACCEPTED, providerName, providerReferenceId, false, null);
    }

    public static ChannelDeliveryOutcome delivered(String providerName, String providerReferenceId) {
        return new ChannelDeliveryOutcome(
                NotificationDeliveryStatus.DELIVERED, providerName, providerReferenceId, false, null);
    }

    public static ChannelDeliveryOutcome temporaryFailure(String providerName, String failureReason) {
        return new ChannelDeliveryOutcome(
                NotificationDeliveryStatus.FAILED, providerName, null, true, failureReason);
    }

    public static ChannelDeliveryOutcome permanentFailure(String providerName, String failureReason) {
        return new ChannelDeliveryOutcome(
                NotificationDeliveryStatus.PERMANENTLY_FAILED, providerName, null, false, failureReason);
    }
}
