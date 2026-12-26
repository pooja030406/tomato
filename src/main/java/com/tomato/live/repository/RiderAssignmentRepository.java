package com.tomato.live.repository;

import com.tomato.live.entity.*;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface RiderAssignmentRepository extends JpaRepository<RiderAssignment, UUID> {
    @Query("select a from RiderAssignment a where a.orderId = :order")
    Optional<RiderAssignment> forOrder(@Param("order") UUID orderId);
}
