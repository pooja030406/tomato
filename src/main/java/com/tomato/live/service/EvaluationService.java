package com.tomato.live.service;

import com.tomato.live.dto.Requests.ActorsRequest;
import com.tomato.live.dto.Responses.*;
import com.tomato.live.entity.Role;
import com.tomato.live.entity.User;
import com.tomato.live.exception.ApiException;
import com.tomato.live.security.JwtService;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EvaluationService {
    private final AuthService auth;
    private final JwtService jwt;
    private final LocationService locations;
    private final boolean enabled;

    public EvaluationService(AuthService auth, JwtService jwt, LocationService locations,
                             @Value("${app.eval-actors-enabled}") boolean enabled) {
        this.auth = auth;
        this.jwt = jwt;
        this.locations = locations;
        this.enabled = enabled;
    }

    @Transactional
    public Actors create(ActorsRequest req) {
        if (!enabled) throw ApiException.notFound("Resource");
        List<RiderActor> riders = new ArrayList<>();
        List<Actor> restaurants = new ArrayList<>();
        List<Actor> customers = new ArrayList<>();
        for (int i = 0; i < req.riders(); i++) {
            User u = user(Role.RIDER);
            auth.insertRider(u.id, req.riderCapacity());
            locations.store(u.id, jitter(req.near().lat(), 90), jitter(req.near().lng(), 180));
            riders.add(new RiderActor(u.id.toString(), jwt.issue(u.id, u.role), req.riderCapacity()));
        }
        for (int i = 0; i < req.restaurants(); i++) {
            User u = user(Role.RESTAURANT);
            auth.insertRestaurant(u.id, "Eval Restaurant " + (i + 1),
                    jitter(req.near().lat(), 90), jitter(req.near().lng(), 180));
            restaurants.add(new Actor(u.id.toString(), jwt.issue(u.id, u.role)));
        }
        for (int i = 0; i < req.customers(); i++) {
            User u = user(Role.CUSTOMER);
            customers.add(new Actor(u.id.toString(), jwt.issue(u.id, u.role)));
        }
        return new Actors(riders, restaurants, customers);
    }

    private User user(Role role) {
        return auth.insert("eval-" + UUID.randomUUID() + "@eval.local", null, role);
    }

    /** Offset of at most about 1 km, kept inside the coordinate limits Redis accepts. */
    private static double jitter(double value, double limit) {
        double max = limit == 90 ? 85.0 : 179.99;
        double moved = value + ThreadLocalRandom.current().nextDouble(-0.008, 0.008);
        return Math.max(-max, Math.min(max, moved));
    }
}
