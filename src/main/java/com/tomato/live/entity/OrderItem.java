package com.tomato.live.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "order_items")
public class OrderItem {
    @Id public UUID id;
    @Column(name = "order_id") public UUID orderId;
    public String name;
    public int quantity;
    @Column(name = "unit_price") public BigDecimal unitPrice;
}
