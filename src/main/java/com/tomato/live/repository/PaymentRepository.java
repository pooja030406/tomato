package com.tomato.live.repository;

import com.tomato.live.entity.*;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {
    Optional<Payment> findFirstByOrderIdOrderByCreatedAtDescIdDesc(UUID orderId);

    List<Payment> findByOrderIdOrderByCreatedAtDescIdDesc(UUID orderId);

    Optional<Payment> findByProviderPaymentId(String providerPaymentId);
}
