package com.freshin.backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.freshin.backend.entity.CouponUsage;

public interface CouponUsageRepository extends JpaRepository<CouponUsage, Long> {

    boolean existsByCouponIdAndUserId(Long couponId, Long userId);

    long countByCouponIdAndUserId(Long couponId, Long userId);

    Optional<CouponUsage> findByOrderId(Long orderId);
}
