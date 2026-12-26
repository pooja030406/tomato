package com.tomato.live.repository;

import com.tomato.live.entity.*;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface OrderEventRepository extends JpaRepository<OrderEvent, UUID> {
    @Query("select e from OrderEvent e where e.orderId = :order order by e.createdAt")
    List<OrderEvent> history(@Param("order") UUID orderId);
}
