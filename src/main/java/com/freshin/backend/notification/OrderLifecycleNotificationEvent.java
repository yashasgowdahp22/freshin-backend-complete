package com.freshin.backend.notification;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import com.freshin.backend.entity.NotificationType;
import com.freshin.backend.entity.Order;

/**
 * Domain event emitted inside order, payment, and delivery write transactions and handled after commit.
 */
public record OrderLifecycleNotificationEvent(
        String eventKey,
        NotificationType type,
        Long userId,
        Long orderId,
        String orderNumber,
        String title,
        String message,
        List<String> templateParameters) {

    public static OrderLifecycleNotificationEvent orderPlaced(Order order) {
        String amountText = formatAmount(order.getTotalAmount());
        String firstName = extractFirstName(order);
        return new OrderLifecycleNotificationEvent(
                "ORDER_PLACED:order:" + order.getId(),
                NotificationType.ORDER_PLACED,
                order.getUser().getId(),
                order.getId(),
                order.getOrderNumber(),
                "Order Placed",
                "Your order " + order.getOrderNumber() + " for Rs. " + amountText + " has been placed successfully.",
                List.of(firstName, order.getOrderNumber(), amountText));
    }

    public static OrderLifecycleNotificationEvent paymentSuccess(Order order, BigDecimal paidAmount) {
        String amountText = formatAmount(paidAmount != null ? paidAmount : order.getTotalAmount());
        String firstName = extractFirstName(order);
        return new OrderLifecycleNotificationEvent(
                "PAYMENT_SUCCESS:order:" + order.getId(),
                NotificationType.PAYMENT_SUCCESS,
                order.getUser().getId(),
                order.getId(),
                order.getOrderNumber(),
                "Payment Confirmed",
                "Payment of Rs. " + amountText + " for order " + order.getOrderNumber() + " was confirmed.",
                List.of(firstName, order.getOrderNumber(), amountText));
    }

    public static OrderLifecycleNotificationEvent paymentFailed(
            Order order,
            Long paymentId,
            String gatewayPaymentId) {
        String ref = (gatewayPaymentId != null && !gatewayPaymentId.isBlank())
                ? gatewayPaymentId.trim()
                : "payment-" + paymentId;
        String firstName = extractFirstName(order);
        return new OrderLifecycleNotificationEvent(
                "PAYMENT_FAILED:order:" + order.getId() + ":ref:" + ref,
                NotificationType.PAYMENT_FAILED,
                order.getUser().getId(),
                order.getId(),
                order.getOrderNumber(),
                "Payment Failed",
                "Payment for order " + order.getOrderNumber()
                        + " could not be completed. You can retry payment from your orders.",
                List.of(firstName, order.getOrderNumber()));
    }

    public static OrderLifecycleNotificationEvent orderDispatched(Order order) {
        String firstName = extractFirstName(order);
        return new OrderLifecycleNotificationEvent(
                "ORDER_DISPATCHED:order:" + order.getId(),
                NotificationType.ORDER_DISPATCHED,
                order.getUser().getId(),
                order.getId(),
                order.getOrderNumber(),
                "Order Out for Delivery",
                "Your order " + order.getOrderNumber() + " has been dispatched and is out for delivery.",
                List.of(firstName, order.getOrderNumber()));
    }

    public static OrderLifecycleNotificationEvent orderDelivered(Order order) {
        String firstName = extractFirstName(order);
        return new OrderLifecycleNotificationEvent(
                "ORDER_DELIVERED:order:" + order.getId(),
                NotificationType.ORDER_DELIVERED,
                order.getUser().getId(),
                order.getId(),
                order.getOrderNumber(),
                "Order Delivered",
                "Your order " + order.getOrderNumber()
                        + " has been delivered. Thank you for shopping with Fresh.in!",
                List.of(firstName, order.getOrderNumber()));
    }

    public static OrderLifecycleNotificationEvent orderCancelled(Order order) {
        String firstName = extractFirstName(order);
        String refundSuffix = "REFUND_PENDING".equalsIgnoreCase(order.getPaymentStatus())
                ? " Refund will be processed where applicable."
                : "";
        return new OrderLifecycleNotificationEvent(
                "ORDER_CANCELLED:order:" + order.getId(),
                NotificationType.ORDER_CANCELLED,
                order.getUser().getId(),
                order.getId(),
                order.getOrderNumber(),
                "Order Cancelled",
                "Your order " + order.getOrderNumber() + " has been cancelled." + refundSuffix,
                List.of(firstName, order.getOrderNumber()));
    }

    private static String extractFirstName(Order order) {
        String fullName = order.getUser() != null ? order.getUser().getFullName() : null;
        if (fullName == null || fullName.isBlank()) {
            return "Customer";
        }
        return fullName.trim().split("\\s+")[0];
    }

    private static String formatAmount(BigDecimal amount) {
        if (amount == null) {
            return "0.00";
        }
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
