package com.freshin.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.Payment;

import jakarta.persistence.LockModeType;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    @Query("SELECT p FROM Payment p WHERE p.order.id = :orderId ORDER BY p.createdAt DESC, p.id DESC")
    List<Payment> findByOrderIdOrderByCreatedAtDesc(@Param("orderId") Long orderId);

    Optional<Payment> findTopByOrderIdOrderByCreatedAtDescIdDesc(Long orderId);

    default Optional<Payment> findTopByOrderIdOrderByCreatedAtDesc(Long orderId) {
        return findTopByOrderIdOrderByCreatedAtDescIdDesc(orderId);
    }

    Optional<Payment> findByGatewayOrderId(String gatewayOrderId);

    @Query("SELECT p FROM Payment p JOIN FETCH p.order WHERE p.gatewayOrderId = :gatewayOrderId")
    Optional<Payment> findByGatewayOrderIdWithOrder(@Param("gatewayOrderId") String gatewayOrderId);

    @Query("SELECT p.id AS paymentId, p.order.id AS orderId FROM Payment p WHERE p.gatewayOrderId = :gatewayOrderId")
    Optional<PaymentOrderIds> findIdsByGatewayOrderId(@Param("gatewayOrderId") String gatewayOrderId);

    interface PaymentOrderIds {
        Long getPaymentId();
        Long getOrderId();
    }

    @Query("SELECT p.id FROM Payment p WHERE p.order.id = :orderId ORDER BY p.createdAt DESC, p.id DESC")
    List<Long> findIdsByOrderIdOrderByCreatedAtDesc(@Param("orderId") Long orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.id IN :ids ORDER BY p.createdAt DESC, p.id DESC")
    List<Payment> findAllByIdInForUpdate(@Param("ids") List<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.order.id = :orderId ORDER BY p.createdAt DESC, p.id DESC")
    List<Payment> findByOrderIdForUpdate(@Param("orderId") Long orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p JOIN FETCH p.order WHERE p.id = :id")
    Optional<Payment> findByIdForUpdate(@Param("id") Long id);

    @Query("SELECT p FROM Payment p JOIN FETCH p.order o JOIN FETCH o.user ORDER BY p.createdAt DESC, p.id DESC")
    List<Payment> findAllWithOrderOrderByCreatedAtDesc();

    @Query("SELECT p FROM Payment p JOIN FETCH p.order o JOIN FETCH o.user WHERE p.id = :id")
    Optional<Payment> findByIdWithOrder(@Param("id") Long id);

    boolean existsByOrderIdAndStatus(Long orderId, String status);

    boolean existsByOrderIdAndStatusAndIdNot(Long orderId, String status, Long id);
}