package com.tomato.live.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "users")
public class User {
    @Id public UUID id;
    public String email;
    @Column(name = "password_hash") public String passwordHash;
    @Enumerated(EnumType.STRING) public Role role;
    @Column(name = "created_at") public Instant createdAt;
}
