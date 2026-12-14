package com.freshin.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.OrderStatusHistory;

public interface OrderStatusHistoryRepository extends JpaRepository<OrderStatusHistory, Long> {

    @Query("SELECT h FROM OrderStatusHistory h LEFT JOIN FETCH h.changedBy WHERE h.order.id = :orderId ORDER BY h.changedAt ASC")
    List<OrderStatusHistory> findByOrderIdOrderByChangedAtAsc(@Param("orderId") Long orderId);

    @Query("SELECT h FROM OrderStatusHistory h LEFT JOIN FETCH h.changedBy WHERE h.order.id IN :orderIds ORDER BY h.order.id ASC, h.changedAt ASC")
    List<OrderStatusHistory> findByOrderIdInOrderByChangedAtAsc(@Param("orderIds") List<Long> orderIds);
}