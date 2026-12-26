package com.tomato.live.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "menu_items")
public class MenuItem {
    @Id public UUID id;
    @Column(name = "restaurant_id") public UUID restaurantId;
    public String name;
    public BigDecimal price;
    public boolean available;
}
