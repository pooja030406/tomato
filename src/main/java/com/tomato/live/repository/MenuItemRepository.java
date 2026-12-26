package com.tomato.live.repository;

import com.tomato.live.entity.*;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface MenuItemRepository extends JpaRepository<MenuItem, UUID> {
    @Query("select m from MenuItem m where m.restaurantId = :rid order by m.name")
    List<MenuItem> forRestaurant(@Param("rid") UUID restaurantId);
}
