package com.tomato.live.service;

import com.tomato.live.dto.Requests.LoginRequest;
import com.tomato.live.dto.Requests.RegisterRequest;
import com.tomato.live.dto.Responses.AuthResponse;
import com.tomato.live.entity.*;
import com.tomato.live.exception.ApiException;
import com.tomato.live.repository.*;
import com.tomato.live.security.JwtService;
import java.time.Clock;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    private final UserRepository users;
    private final RiderRepository riders;
    private final RestaurantRepository restaurants;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final Clock clock;
    private final int defaultCapacity;

    public AuthService(UserRepository users, RiderRepository riders, RestaurantRepository restaurants,
                       PasswordEncoder encoder, JwtService jwt, Clock clock,
                       @Value("${app.rider.default-capacity}") int defaultCapacity) {
        this.users = users;
        this.riders = riders;
        this.restaurants = restaurants;
        this.encoder = encoder;
        this.jwt = jwt;
        this.clock = clock;
        this.defaultCapacity = defaultCapacity;
    }

    @Transactional
    public AuthResponse register(RegisterRequest req) {
        if (req.role() == Role.ADMIN) throw ApiException.forbidden();
        User u = create(req);
        return new AuthResponse(u.id, u.role, jwt.issue(u.id, u.role));
    }

    /** Internal creation, also used by seed data (which may create an admin). */
    @Transactional
    public User create(RegisterRequest req) {
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        if (users.findByEmail(email).isPresent()) {
            throw ApiException.conflict("EMAIL_TAKEN", "Email is already registered.");
        }
        if (req.role() == Role.RESTAURANT
                && (req.name() == null || req.name().isBlank() || req.lat() == null || req.lng() == null)) {
            throw ApiException.badRequest("Restaurants require name, lat and lng.");
        }
        User u = insert(email, encoder.encode(req.password()), req.role());
        if (req.role() == Role.RIDER) insertRider(u.id, defaultCapacity);
        if (req.role() == Role.RESTAURANT) insertRestaurant(u.id, req.name(), req.lat(), req.lng());
        return u;
    }

    public User insert(String email, String passwordHash, Role role) {
        User u = new User();
        u.id = UUID.randomUUID();
        u.email = email;
        u.passwordHash = passwordHash;
        u.role = role;
        u.createdAt = clock.instant();
        return users.save(u);
    }

    public void insertRider(UUID id, int capacity) {
        Rider r = new Rider();
        r.id = id;
        r.capacity = capacity;
        riders.save(r);
    }

    public void insertRestaurant(UUID id, String name, double lat, double lng) {
        Restaurant r = new Restaurant();
        r.id = id;
        r.name = name;
        r.lat = lat;
        r.lng = lng;
        restaurants.save(r);
    }

    public AuthResponse login(LoginRequest req) {
        return users.findByEmail(req.email().trim().toLowerCase(Locale.ROOT))
                .filter(u -> u.passwordHash != null && encoder.matches(req.password(), u.passwordHash))
                .map(u -> new AuthResponse(u.id, u.role, jwt.issue(u.id, u.role)))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS",
                        "Invalid email or password."));
    }
}
