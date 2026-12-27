package com.tomato.live.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "payments")
public class Payment {
    @Id public UUID id;
    @Column(name = "order_id") public UUID orderId;
    @Column(name = "provider_payment_id") public String providerPaymentId;
    public BigDecimal amount;
    @Enumerated(EnumType.STRING) public PaymentStatus status;
    @Column(name = "created_at") public Instant createdAt;
}
