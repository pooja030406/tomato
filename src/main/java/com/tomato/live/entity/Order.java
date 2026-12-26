package com.tomato.live.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity(name = "CustomerOrder") @Table(name = "orders")
public class Order {
    @Id public UUID id;
    @Column(name = "customer_id") public UUID customerId;
    @Column(name = "restaurant_id") public UUID restaurantId;
    @Enumerated(EnumType.STRING) public OrderStatus status;
    public BigDecimal total;
    @Enumerated(EnumType.STRING) @Column(name = "payment_status") public PaymentStatus paymentStatus;
    @Column(name = "assigned_rider_id") public UUID assignedRiderId;
    @Column(name = "delivery_lat") public double deliveryLat;
    @Column(name = "delivery_lng") public double deliveryLng;
    @Column(name = "next_dispatch_at") public Instant nextDispatchAt;
    @Column(name = "created_at") public Instant createdAt;
    @Column(name = "updated_at") public Instant updatedAt;
    @Version public Long version;
}
