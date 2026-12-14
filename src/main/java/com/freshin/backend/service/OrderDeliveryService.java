package com.freshin.backend.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.DeliveryAssignmentRequestDTO;
import com.freshin.backend.dto.responseDTO.OrderDeliveryResponseDTO;
import com.freshin.backend.entity.DeliveryPartner;
import com.freshin.backend.entity.Order;
import com.freshin.backend.entity.OrderDelivery;
import com.freshin.backend.entity.OrderStatusHistory;
import com.freshin.backend.entity.User;
import com.freshin.backend.notification.OrderLifecycleNotificationEvent;
import com.freshin.backend.repository.DeliveryPartnerRepository;
import com.freshin.backend.repository.OrderDeliveryRepository;
import com.freshin.backend.repository.OrderRepository;
import com.freshin.backend.repository.OrderStatusHistoryRepository;
import com.freshin.backend.repository.PaymentRepository;
import com.freshin.backend.security.SecurityUtils;

@Service
public class OrderDeliveryService {

    private static final Set<String> ACTIVE_DELIVERY_STATUSES = Set.of(
            "ASSIGNED", "SORTING_AT_HUB", "READY_FOR_PICKUP", "IN_TRANSIT"
    );

    private final OrderDeliveryRepository orderDeliveryRepository;
    private final OrderRepository orderRepository;
    private final DeliveryPartnerRepository deliveryPartnerRepository;
    private final OrderStatusHistoryRepository orderStatusHistoryRepository;
    private final PaymentRepository paymentRepository;
    private final InventoryService inventoryService;
    private final SecurityUtils securityUtils;
    private ApplicationEventPublisher applicationEventPublisher;

    @Autowired(required = false)
    public void setApplicationEventPublisher(ApplicationEventPublisher applicationEventPublisher) {
        this.applicationEventPublisher = applicationEventPublisher;
    }

    public OrderDeliveryService(
            OrderDeliveryRepository orderDeliveryRepository,
            OrderRepository orderRepository,
            DeliveryPartnerRepository deliveryPartnerRepository,
            OrderStatusHistoryRepository orderStatusHistoryRepository,
            PaymentRepository paymentRepository,
            InventoryService inventoryService,
            SecurityUtils securityUtils) {
        this.orderDeliveryRepository = orderDeliveryRepository;
        this.orderRepository = orderRepository;
        this.deliveryPartnerRepository = deliveryPartnerRepository;
        this.orderStatusHistoryRepository = orderStatusHistoryRepository;
        this.paymentRepository = paymentRepository;
        this.inventoryService = inventoryService;
        this.securityUtils = securityUtils;
    }

    @Transactional(readOnly = true)
    public List<OrderDeliveryResponseDTO> getAllDeliveries() {
        return orderDeliveryRepository.findAllWithDetailsOrderByOrderCreatedAtDesc()
                .stream()
                .map(OrderDeliveryService::toOrderDeliveryResponseDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public OrderDeliveryResponseDTO getDeliveryByOrderId(Long orderId) {
        OrderDelivery delivery = orderDeliveryRepository.findByOrderIdWithDetails(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Delivery record not found"));
        securityUtils.requireOwnerOrAdmin(delivery.getOrder().getUser().getId());
        return toOrderDeliveryResponseDTO(delivery);
    }

    @Transactional
    public OrderDeliveryResponseDTO assignOrUpdateDelivery(Long pathOrderId, DeliveryAssignmentRequestDTO request) {
        Long orderId = pathOrderId != null ? pathOrderId : request.getOrderId();
        if (orderId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Order ID is required");
        }

        Order order = orderRepository.findByIdWithDetails(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        if ("CANCELLED".equalsIgnoreCase(order.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Cannot assign or update delivery for a cancelled order");
        }

        OrderDelivery delivery = orderDeliveryRepository.findByOrderId(orderId)
                .orElseGet(() -> {
                    OrderDelivery created = new OrderDelivery();
                    created.setOrder(order);
                    created.setStatus("UNASSIGNED");
                    return created;
                });

        if (request.getDeliveryPartnerId() != null) {
            DeliveryPartner newPartner = deliveryPartnerRepository.findById(request.getDeliveryPartnerId())
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Delivery partner not found"));
            if ("INACTIVE".equalsIgnoreCase(newPartner.getStatus())
                    || "OFFLINE".equalsIgnoreCase(newPartner.getStatus())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Selected delivery partner is currently " + newPartner.getStatus());
            }

            DeliveryPartner previousPartner = delivery.getDeliveryPartner();
            if (previousPartner != null && !previousPartner.getId().equals(newPartner.getId())) {
                releasePartnerIfIdle(previousPartner, delivery.getId());
            }

            delivery.setDeliveryPartner(newPartner);
            if (delivery.getAssignedAt() == null) {
                delivery.setAssignedAt(LocalDateTime.now());
            }
            if (!"DELIVERED".equalsIgnoreCase(request.getStatus())) {
                newPartner.setStatus("BUSY");
                deliveryPartnerRepository.save(newPartner);
            }
            if (request.getStatus() == null && "UNASSIGNED".equalsIgnoreCase(delivery.getStatus())) {
                delivery.setStatus("ASSIGNED");
            }
        }

        if (request.getEstimatedDeliveryTime() != null) {
            delivery.setEstimatedDeliveryTime(request.getEstimatedDeliveryTime());
        }
        if (request.getDeliveryNotes() != null) {
            delivery.setDeliveryNotes(request.getDeliveryNotes().trim());
        }

        String requestedStatus = request.getStatus() != null && !request.getStatus().isBlank()
                ? request.getStatus().trim().toUpperCase(Locale.ROOT)
                : null;

        if (requestedStatus != null) {
            if ("DELIVERED".equals(order.getStatus()) && !"DELIVERED".equals(requestedStatus)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Delivered order cannot transition back to " + requestedStatus);
            }
            delivery.setStatus(requestedStatus);
            syncTimestampsAndOrderStatus(order, delivery, requestedStatus);
        }

        OrderDelivery saved = orderDeliveryRepository.save(delivery);
        return toOrderDeliveryResponseDTO(saved);
    }

    private void syncTimestampsAndOrderStatus(Order order, OrderDelivery delivery, String deliveryStatus) {
        User admin = inventoryService.resolveAuthenticatedUserOrNull();
        String previousOrderStatus = order.getStatus();

        switch (deliveryStatus) {
            case "IN_TRANSIT":
                if (delivery.getPickedUpAt() == null) {
                    delivery.setPickedUpAt(LocalDateTime.now());
                }
                if (!"OUT_FOR_DELIVERY".equals(previousOrderStatus) && !"DELIVERED".equals(previousOrderStatus)) {
                    order.setStatus("OUT_FOR_DELIVERY");
                    orderRepository.save(order);
                    appendOrderHistory(order, previousOrderStatus, "OUT_FOR_DELIVERY", admin,
                            "Order picked up by delivery partner");
                    publishNotification(OrderLifecycleNotificationEvent.orderDispatched(order));
                }
                break;
            case "DELIVERED":
                if (delivery.getPickedUpAt() == null) {
                    delivery.setPickedUpAt(LocalDateTime.now());
                }
                if (delivery.getDeliveredAt() == null) {
                    delivery.setDeliveredAt(LocalDateTime.now());
                }
                if (delivery.getDeliveryPartner() != null) {
                    releasePartnerIfIdle(delivery.getDeliveryPartner(), delivery.getId());
                }
                if (!"DELIVERED".equals(previousOrderStatus)) {
                    order.setStatus("DELIVERED");
                    if ("COD".equalsIgnoreCase(order.getPaymentMethod())) {
                        order.setPaymentStatus("PAID");
                        paymentRepository.findTopByOrderIdOrderByCreatedAtDesc(order.getId())
                                .ifPresent(payment -> {
                                    payment.setStatus("PAID");
                                    paymentRepository.save(payment);
                                });
                    }
                    orderRepository.save(order);
                    appendOrderHistory(order, previousOrderStatus, "DELIVERED", admin,
                            "Order delivered to customer");
                    publishNotification(OrderLifecycleNotificationEvent.orderDelivered(order));
                }
                break;
            case "CANCELLED":
                if (delivery.getDeliveryPartner() != null) {
                    releasePartnerIfIdle(delivery.getDeliveryPartner(), delivery.getId());
                }
                break;
            default:
                break;
        }
    }

    private void publishNotification(OrderLifecycleNotificationEvent event) {
        if (applicationEventPublisher != null && event != null) {
            applicationEventPublisher.publishEvent(event);
        }
    }

    private void releasePartnerIfIdle(DeliveryPartner partner, Long excludingDeliveryId) {
        boolean hasOtherActive = orderDeliveryRepository.findAllWithDetailsOrderByOrderCreatedAtDesc()
                .stream()
                .filter(d -> !d.getId().equals(excludingDeliveryId))
                .filter(d -> d.getDeliveryPartner() != null && d.getDeliveryPartner().getId().equals(partner.getId()))
                .anyMatch(d -> ACTIVE_DELIVERY_STATUSES.contains(d.getStatus()));
        if (!hasOtherActive && "BUSY".equalsIgnoreCase(partner.getStatus())) {
            partner.setStatus("AVAILABLE");
            deliveryPartnerRepository.save(partner);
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

    public static OrderDeliveryResponseDTO toOrderDeliveryResponseDTO(OrderDelivery delivery) {
        if (delivery == null) {
            return null;
        }
        OrderDeliveryResponseDTO dto = new OrderDeliveryResponseDTO();
        dto.setId(delivery.getId());
        if (delivery.getOrder() != null) {
            Order order = delivery.getOrder();
            dto.setOrderId(order.getId());
            dto.setOrderNumber(order.getOrderNumber());
            dto.setCustomerName(order.getDeliveryFullName());
            dto.setCustomerMobile(order.getDeliveryMobileNumber());
            dto.setDeliveryAddress(String.join(", ",
                    order.getDeliveryHouseNo(),
                    order.getDeliveryStreetArea(),
                    order.getDeliveryCity(),
                    order.getDeliveryState() + " - " + order.getDeliveryPinCode()));
        }
        if (delivery.getDeliveryPartner() != null) {
            DeliveryPartner partner = delivery.getDeliveryPartner();
            dto.setDeliveryPartnerId(partner.getId());
            dto.setDeliveryPartnerName(partner.getName());
            dto.setDeliveryPartnerPhone(partner.getPhone());
            dto.setDeliveryPartnerVehicle(partner.getVehicleType());
        }
        dto.setStatus(delivery.getStatus());
        dto.setAssignedAt(delivery.getAssignedAt());
        dto.setEstimatedDeliveryTime(delivery.getEstimatedDeliveryTime());
        dto.setPickedUpAt(delivery.getPickedUpAt());
        dto.setDeliveredAt(delivery.getDeliveredAt());
        dto.setDeliveryNotes(delivery.getDeliveryNotes());
        return dto;
    }
}
