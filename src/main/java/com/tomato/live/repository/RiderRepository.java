package com.tomato.live.repository;

import com.tomato.live.entity.*;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface RiderRepository extends JpaRepository<Rider, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Rider r where r.id = :id")
    Optional<Rider> lockById(@Param("id") UUID id);

    /** Never waits, so dispatch transactions cannot deadlock on riders. */
    @Query(value = "select * from riders where id = :id and active_load < capacity for update skip locked", nativeQuery = true)
    Optional<Rider> lockIfAvailable(@Param("id") UUID id);

    @Modifying
    @Query("update Rider r set r.lastSeenAt = :at where r.id = :id")
    void touch(@Param("id") UUID id, @Param("at") Instant at);
}
