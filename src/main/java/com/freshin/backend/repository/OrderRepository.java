package com.freshin.backend.repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.Order;

import jakarta.persistence.LockModeType;

public interface OrderRepository extends JpaRepository<Order, Long>, JpaSpecificationExecutor<Order> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Order o WHERE o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Order o WHERE o.id = :id AND o.user.id = :userId")
    Optional<Order> findByIdAndUserIdForUpdate(@Param("id") Long id, @Param("userId") Long userId);

    @Query("SELECT DISTINCT o FROM Order o JOIN FETCH o.user JOIN FETCH o.market LEFT JOIN FETCH o.items i LEFT JOIN FETCH i.vendorListing vl LEFT JOIN FETCH vl.product WHERE o.user.id = :userId ORDER BY o.createdAt DESC")
    List<Order> findByUserIdWithDetails(@Param("userId") Long userId);

    @Query("SELECT DISTINCT o FROM Order o JOIN FETCH o.market LEFT JOIN FETCH o.items i LEFT JOIN FETCH i.vendorListing WHERE o.id = :id AND o.user.id = :userId")
    Optional<Order> findByIdAndUserIdWithDetails(@Param("id") Long id, @Param("userId") Long userId);

    @Query("SELECT DISTINCT o FROM Order o JOIN FETCH o.user JOIN FETCH o.market LEFT JOIN FETCH o.items i LEFT JOIN FETCH i.vendorListing WHERE o.id = :id")
    Optional<Order> findByIdWithDetails(@Param("id") Long id);

    @Query("SELECT DISTINCT o FROM Order o JOIN FETCH o.user JOIN FETCH o.market LEFT JOIN FETCH o.items i LEFT JOIN FETCH i.vendorListing vl LEFT JOIN FETCH vl.product WHERE o.user.id = :userId AND o.idempotencyKey = :idempotencyKey")
    Optional<Order> findByUserIdAndIdempotencyKeyWithDetails(
            @Param("userId") Long userId,
            @Param("idempotencyKey") String idempotencyKey);

    @Query("SELECT DISTINCT o FROM Order o JOIN FETCH o.user JOIN FETCH o.market LEFT JOIN FETCH o.items i LEFT JOIN FETCH i.vendorListing ORDER BY o.createdAt DESC")
    List<Order> findAllWithDetailsOrderByCreatedAtDesc();

    @Query("SELECT o.id FROM Order o ORDER BY o.createdAt DESC, o.id DESC")
    List<Long> findRecentOrderIds(Pageable pageable);

    @Query("SELECT DISTINCT o FROM Order o JOIN FETCH o.user JOIN FETCH o.market LEFT JOIN FETCH o.items i LEFT JOIN FETCH i.vendorListing vl LEFT JOIN FETCH vl.product WHERE o.id IN :ids ORDER BY o.createdAt DESC, o.id DESC")
    List<Order> findWithDetailsByIdInOrderByCreatedAtDesc(@Param("ids") List<Long> ids);

    List<Order> findByUserIdOrderByCreatedAtDesc(Long userId);

    @Query("SELECT COALESCE(SUM(o.totalAmount), 0) FROM Order o WHERE o.status <> 'CANCELLED'")
    BigDecimal sumNonCancelledRevenue();

    @Query("SELECT COALESCE(SUM(o.totalAmount), 0) FROM Order o WHERE UPPER(o.status) <> 'CANCELLED' AND UPPER(o.paymentStatus) = 'PAID'")
    BigDecimal sumPaidRevenue();

    @Query("SELECT COUNT(o) FROM Order o WHERE o.status IN :statuses")
    long countByStatusIn(@Param("statuses") List<String> statuses);

    long countByStatus(String status);

    List<Order> findByCreatedAtBetweenOrderByCreatedAtAsc(LocalDateTime start, LocalDateTime end);

    @Query("SELECT o.user.id, COUNT(o), COALESCE(SUM(CASE WHEN UPPER(o.status) <> 'CANCELLED' AND UPPER(o.paymentStatus) = 'PAID' THEN o.totalAmount ELSE 0 END), 0) FROM Order o GROUP BY o.user.id")
    List<Object[]> aggregateCustomerOrderStats();

    @Query("""
            SELECT o.user.id, COUNT(o)
            FROM Order o
            WHERE (
                    (
                      UPPER(o.status) IN ('CONFIRMED', 'PROCESSING', 'PACKED', 'OUT_FOR_DELIVERY', 'DELIVERED')
                      AND UPPER(o.paymentStatus) = 'PAID'
                    )
                    OR (
                      UPPER(o.paymentMethod) = 'COD'
                      AND UPPER(o.paymentStatus) = 'COD_PENDING'
                      AND UPPER(o.status) IN ('PENDING', 'CONFIRMED', 'PROCESSING', 'PACKED', 'OUT_FOR_DELIVERY')
                    )
                  )
              AND o.createdAt BETWEEN :start AND :end
            GROUP BY o.user.id
            """)
    List<Object[]> countQualifyingOrdersByUserInRange(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);
}