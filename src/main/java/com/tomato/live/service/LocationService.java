package com.tomato.live.service;

import com.tomato.live.dto.Responses.Point;
import com.tomato.live.exception.ApiException;
import com.tomato.live.repository.RiderRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.Metrics;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoSearchCommandArgs;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LocationService {
    private static final String GEO = "riders:geo";
    private static final String SEEN = "rider:last_seen:";

    private final StringRedisTemplate redis;
    private final RiderRepository riders;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final double radiusKm;
    private final long offlineSeconds;

    public LocationService(StringRedisTemplate redis, RiderRepository riders, ApplicationEventPublisher events,
                           Clock clock, @Value("${app.dispatch.radius-km}") double radiusKm,
                           @Value("${app.rider.offline-seconds}") long offlineSeconds) {
        this.redis = redis;
        this.riders = riders;
        this.events = events;
        this.clock = clock;
        this.radiusKm = radiusKm;
        this.offlineSeconds = offlineSeconds;
    }

    @Transactional
    public void update(UUID riderId, double lat, double lng) {
        // Redis GEO cannot index latitudes beyond the Web Mercator limit.
        if (Math.abs(lat) > 85.05112878) throw ApiException.badRequest("Latitude is outside the supported range.");
        if (!riders.existsById(riderId)) throw ApiException.notFound("Rider");
        store(riderId, lat, lng);
        if (Boolean.TRUE.equals(redis.opsForValue()
                .setIfAbsent("rider:db_sync:" + riderId, "1", Duration.ofSeconds(10)))) {
            riders.touch(riderId, clock.instant());
        }
        events.publishEvent(new TrackingEvents.RiderMoved(riderId));
    }

    public void store(UUID riderId, double lat, double lng) {
        redis.opsForGeo().add(GEO, new org.springframework.data.geo.Point(lng, lat), riderId.toString());
        redis.opsForValue().set(SEEN + riderId, Long.toString(clock.millis()),
                Duration.ofSeconds(offlineSeconds * 2));
    }

    public boolean isOnline(UUID riderId) {
        return fresh(redis.opsForValue().get(SEEN + riderId));
    }

    private boolean fresh(String lastSeen) {
        return lastSeen != null && clock.millis() - Long.parseLong(lastSeen) <= offlineSeconds * 1000;
    }

    /** Online riders within the radius, nearest first. */
    public List<UUID> nearbyOnline(double lat, double lng) {
        var found = redis.opsForGeo().search(GEO, GeoReference.fromCoordinate(lng, lat),
                new Distance(radiusKm, Metrics.KILOMETERS), GeoSearchCommandArgs.newGeoSearchArgs().sortAscending());
        if (found == null || found.getContent().isEmpty()) return List.of();
        List<String> ids = found.getContent().stream().map(r -> r.getContent().getName()).toList();
        List<String> seen = redis.opsForValue().multiGet(ids.stream().map(id -> SEEN + id).toList());
        List<UUID> online = new ArrayList<>();
        for (int i = 0; seen != null && i < ids.size(); i++) {
            if (fresh(seen.get(i))) online.add(UUID.fromString(ids.get(i)));
        }
        return online;
    }

    public Optional<Point> position(UUID riderId) {
        var positions = redis.opsForGeo().position(GEO, riderId.toString());
        if (positions == null || positions.isEmpty() || positions.get(0) == null) return Optional.empty();
        return Optional.of(new Point(positions.get(0).getY(), positions.get(0).getX()));
    }
}
