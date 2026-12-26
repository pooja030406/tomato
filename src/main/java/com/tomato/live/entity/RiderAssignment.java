package com.tomato.live.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "rider_assignments")
public class RiderAssignment {
    @Id public UUID id;
    @Column(name = "order_id") public UUID orderId;
    @Column(name = "rider_id") public UUID riderId;
    @Enumerated(EnumType.STRING) public AssignmentStatus status;
    @Column(name = "assigned_at") public Instant assignedAt;
    @Column(name = "completed_at") public Instant completedAt;
}
