package com.freshin.backend.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.freshin.backend.entity.PaymentAttempt;

public interface PaymentAttemptRepository extends JpaRepository<PaymentAttempt, Long> {

    Optional<PaymentAttempt> findByGatewayPaymentId(String gatewayPaymentId);

    List<PaymentAttempt> findByPaymentIdOrderByCreatedAtAsc(Long paymentId);

    List<PaymentAttempt> findByPaymentIdInOrderByCreatedAtAsc(Collection<Long> paymentIds);

    List<PaymentAttempt> findByOrderIdOrderByCreatedAtAsc(Long orderId);
}
