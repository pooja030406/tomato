package com.tomato.live.repository;

import com.tomato.live.entity.*;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface RiderOfferRepository extends JpaRepository<RiderOffer, UUID> {
    /** Projections keep the entity out of the persistence context until its locks are held. */
    @Query("select o.orderId from RiderOffer o where o.id = :id and o.riderId = :rider")
    Optional<UUID> orderIdOf(@Param("id") UUID offerId, @Param("rider") UUID riderId);

    @Query("select o.riderId from RiderOffer o where o.orderId = :order and o.status = com.tomato.live.entity.OfferStatus.PENDING")
    List<UUID> pendingRiderIds(@Param("order") UUID orderId);

    @Query("select o from RiderOffer o where o.orderId = :order and o.status = com.tomato.live.entity.OfferStatus.PENDING")
    List<RiderOffer> pendingForOrder(@Param("order") UUID orderId);

    @Query("select o from RiderOffer o where o.riderId = :rider and o.status = com.tomato.live.entity.OfferStatus.PENDING "
            + "and o.expiresAt > :now order by o.createdAt")
    List<RiderOffer> openForRider(@Param("rider") UUID riderId, @Param("now") Instant now);

    @Query("select o.riderId from RiderOffer o where o.orderId = :order and o.createdAt > :since")
    List<UUID> riderIdsOfferedSince(@Param("order") UUID orderId, @Param("since") Instant since);

    @Query("select o.id from RiderOffer o where o.status = com.tomato.live.entity.OfferStatus.PENDING and o.expiresAt <= :now")
    List<UUID> expiredIds(@Param("now") Instant now);

    @Query("select o.orderId from RiderOffer o where o.id = :id")
    Optional<UUID> orderIdById(@Param("id") UUID offerId);
}
