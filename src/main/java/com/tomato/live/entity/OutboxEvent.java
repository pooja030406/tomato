package com.tomato.live.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "outbox_events")
public class OutboxEvent {
    @Id public UUID id;
    @Column(name = "order_id") public UUID orderId;
    @Column(name = "created_at") public Instant createdAt;
    @Column(name = "published_at") public Instant publishedAt;
}
