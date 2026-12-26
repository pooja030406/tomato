package com.tomato.live.service;

import com.tomato.live.dto.Responses.Point;
import com.tomato.live.dto.Responses.Tracking;
import com.tomato.live.entity.*;
import com.tomato.live.repository.*;
import com.tomato.live.security.AuthUser;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Single-instance SSE broadcaster; replace the map with Redis Pub/Sub to scale out. */
@Service
public class TrackingService {
    private final Map<UUID, List<SseEmitter>> subscribers = new ConcurrentHashMap<>();
    private final OrderService orderService;
    private final OrderRepository orders;
    private final RestaurantRepository restaurants;
    private final LocationService locations;
    private final double speedKmh;

    public TrackingService(OrderService orderService, OrderRepository orders, RestaurantRepository restaurants,
                           LocationService locations, @Value("${app.eta-speed-kmh}") double speedKmh) {
        this.orderService = orderService;
        this.orders = orders;
        this.restaurants = restaurants;
        this.locations = locations;
        this.speedKmh = speedKmh;
    }

    public SseEmitter subscribe(UUID orderId, AuthUser user) {
        orderService.authorized(orderId, user);
        SseEmitter emitter = new SseEmitter(0L);
        List<SseEmitter> list = subscribers.computeIfAbsent(orderId, k -> new CopyOnWriteArrayList<>());
        list.add(emitter);
        emitter.onCompletion(() -> remove(orderId, emitter));
        emitter.onTimeout(() -> remove(orderId, emitter));
        emitter.onError(e -> remove(orderId, emitter));
        // Read after registering so no transition can fall between the snapshot and the stream.
        Order order = orders.findById(orderId).orElseThrow();
        send(orderId, emitter, "snapshot", tracking(order));
        if (isTerminal(order.status)) emitter.complete();
        return emitter;
    }

    /** Computes the estimate from straight-line distance; it is not traffic aware. */
    public Tracking tracking(Order order) {
        Point rider = null;
        Integer eta = null;
        if (order.assignedRiderId != null && !isTerminal(order.status)) {
            rider = locations.position(order.assignedRiderId).orElse(null);
        }
        if (rider != null) {
            double km;
            if (order.status == OrderStatus.PICKED_UP) {
                km = Geo.distanceKm(rider.lat(), rider.lng(), order.deliveryLat, order.deliveryLng);
            } else {
                Restaurant r = restaurants.findById(order.restaurantId).orElseThrow();
                km = Geo.distanceKm(rider.lat(), rider.lng(), r.lat, r.lng)
                        + Geo.distanceKm(r.lat, r.lng, order.deliveryLat, order.deliveryLng);
            }
            eta = Geo.etaMinutes(km, speedKmh);
        }
        return new Tracking(order.id.toString(), order.status, rider, eta);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onStatus(TrackingEvents.StatusChanged event) {
        if (!subscribers.containsKey(event.orderId())) return;
        orders.findById(event.orderId()).ifPresent(order -> {
            for (SseEmitter e : subscribers.getOrDefault(order.id, List.of())) {
                send(order.id, e, "status", tracking(order));
                if (isTerminal(order.status)) e.complete();
            }
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMove(TrackingEvents.RiderMoved event) {
        if (subscribers.isEmpty()) return;
        for (Order order : orders.activeForRider(event.riderId())) {
            List<SseEmitter> list = subscribers.get(order.id);
            if (list == null) continue;
            Tracking t = tracking(order);
            list.forEach(e -> send(order.id, e, "location", t));
        }
    }

    @Scheduled(fixedDelay = 15000)
    public void heartbeat() {
        subscribers.forEach((orderId, list) -> list.forEach(e -> {
            try {
                synchronized (e) {
                    e.send(SseEmitter.event().comment("heartbeat"));
                }
            } catch (IOException | IllegalStateException ex) {
                remove(orderId, e);
            }
        }));
    }

    private void send(UUID orderId, SseEmitter emitter, String name, Tracking data) {
        try {
            synchronized (emitter) {
                emitter.send(SseEmitter.event().name(name).data(data));
            }
        } catch (IOException | IllegalStateException e) {
            remove(orderId, emitter);
        }
    }

    private void remove(UUID orderId, SseEmitter emitter) {
        subscribers.computeIfPresent(orderId, (k, list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }

    private static boolean isTerminal(OrderStatus s) {
        return s == OrderStatus.DELIVERED || s == OrderStatus.CANCELLED;
    }
}
