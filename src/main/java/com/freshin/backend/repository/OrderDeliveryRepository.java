package com.freshin.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.OrderDelivery;

public interface OrderDeliveryRepository extends JpaRepository<OrderDelivery, Long> {

    Optional<OrderDelivery> findByOrderId(Long orderId);

    @Query("SELECT od FROM OrderDelivery od JOIN FETCH od.order o LEFT JOIN FETCH od.deliveryPartner WHERE od.order.id = :orderId")
    Optional<OrderDelivery> findByOrderIdWithDetails(@Param("orderId") Long orderId);

    @Query("SELECT od FROM OrderDelivery od JOIN FETCH od.order o LEFT JOIN FETCH od.deliveryPartner WHERE od.order.id IN :orderIds")
    List<OrderDelivery> findByOrderIdInWithDetails(@Param("orderIds") List<Long> orderIds);

    @Query("SELECT od FROM OrderDelivery od JOIN FETCH od.order o JOIN FETCH o.user LEFT JOIN FETCH od.deliveryPartner ORDER BY o.createdAt DESC")
    List<OrderDelivery> findAllWithDetailsOrderByOrderCreatedAtDesc();
}