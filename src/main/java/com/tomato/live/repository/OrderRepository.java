package com.tomato.live.repository;

import com.tomato.live.entity.*;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<Order, UUID> {
    List<Order> findByCustomerIdOrderByCreatedAtDescIdDesc(UUID customerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CustomerOrder o where o.id = :id")
    Optional<Order> lockById(@Param("id") UUID id);

    @Query("select o from CustomerOrder o where o.restaurantId = :rid order by o.createdAt desc")
    List<Order> forRestaurant(@Param("rid") UUID restaurantId);

    @Query("select o from CustomerOrder o where o.assignedRiderId = :rid and o.status in "
            + "(com.tomato.live.entity.OrderStatus.READY, com.tomato.live.entity.OrderStatus.PICKED_UP)")
    List<Order> activeForRider(@Param("rid") UUID riderId);

    @Query(value = "select * from orders where status = 'READY' and assigned_rider_id is null "
            + "and next_dispatch_at <= :now order by next_dispatch_at limit 100 for update skip locked", nativeQuery = true)
    List<Order> lockDueForDispatch(@Param("now") Instant now);
}
