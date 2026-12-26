package com.tomato.live.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "order_events")
public class OrderEvent {
    @Id public UUID id;
    @Column(name = "order_id") public UUID orderId;
    @Column(name = "actor_id") public UUID actorId;
    @Enumerated(EnumType.STRING) @Column(name = "from_status") public OrderStatus fromStatus;
    @Enumerated(EnumType.STRING) @Column(name = "to_status") public OrderStatus toStatus;
    @Column(name = "created_at") public Instant createdAt;
}
