package com.tomato.live.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "rider_offers")
public class RiderOffer {
    @Id public UUID id;
    @Column(name = "order_id") public UUID orderId;
    @Column(name = "rider_id") public UUID riderId;
    @Enumerated(EnumType.STRING) public OfferStatus status;
    @Column(name = "expires_at") public Instant expiresAt;
    @Column(name = "created_at") public Instant createdAt;
}
