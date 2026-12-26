package com.tomato.live.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "restaurants")
public class Restaurant {
    @Id public UUID id;
    public String name;
    public double lat;
    public double lng;
}
