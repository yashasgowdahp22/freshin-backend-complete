package com.freshin.backend.repository;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.OrderItem;

public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {

    List<OrderItem> findByOrderId(Long orderId);

    @Query("SELECT COALESCE(SUM(oi.quantity), 0) FROM OrderItem oi JOIN oi.order o WHERE oi.vendorListing.product.id = :productId AND o.status <> 'CANCELLED'")
    long sumSoldQuantityByProductId(@Param("productId") Long productId);

    @Query("SELECT oi.vendorListing.product.id, SUM(oi.quantity), SUM(oi.subtotal) FROM OrderItem oi JOIN oi.order o WHERE o.status <> 'CANCELLED' AND oi.vendorListing IS NOT NULL GROUP BY oi.vendorListing.product.id ORDER BY SUM(oi.quantity) DESC")
    List<Object[]> aggregateTopSellingProducts();

    @Query("SELECT c.name, SUM(oi.subtotal), COUNT(DISTINCT o.id) FROM OrderItem oi JOIN oi.order o JOIN oi.vendorListing vl JOIN vl.product p JOIN p.category c WHERE o.status <> 'CANCELLED' GROUP BY c.name ORDER BY SUM(oi.subtotal) DESC")
    List<Object[]> aggregateCategorySales();

    @Query("""
            SELECT oi.vendorListing.product.id, SUM(oi.quantity), SUM(oi.subtotal)
            FROM OrderItem oi
            JOIN oi.order o
            WHERE UPPER(o.status) <> 'CANCELLED'
              AND UPPER(o.paymentStatus) = 'PAID'
              AND oi.vendorListing IS NOT NULL
              AND o.createdAt BETWEEN :start AND :end
            GROUP BY oi.vendorListing.product.id
            ORDER BY SUM(oi.quantity) DESC, SUM(oi.subtotal) DESC
            """)
    List<Object[]> aggregateTopSellingProductsInRange(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end,
            Pageable pageable);

    @Query("""
            SELECT c.name, SUM(oi.subtotal), COUNT(DISTINCT o.id)
            FROM OrderItem oi
            JOIN oi.order o
            JOIN oi.vendorListing vl
            JOIN vl.product p
            JOIN p.category c
            WHERE UPPER(o.status) <> 'CANCELLED'
              AND UPPER(o.paymentStatus) = 'PAID'
              AND o.createdAt BETWEEN :start AND :end
            GROUP BY c.name
            ORDER BY SUM(oi.subtotal) DESC
            """)
    List<Object[]> aggregateCategorySalesInRange(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);
}