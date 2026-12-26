package com.tomato.live.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "riders")
public class Rider {
    @Id public UUID id;
    public int capacity;
    @Column(name = "active_load") public int activeLoad;
    @Column(name = "last_seen_at") public Instant lastSeenAt;

    public void release() {
        if (activeLoad > 0) activeLoad--;
    }
}
