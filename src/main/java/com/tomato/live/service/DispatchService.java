package com.tomato.live.service;

import com.tomato.live.dto.Responses.Offer;
import com.tomato.live.dto.Responses.Offers;
import com.tomato.live.entity.*;
import com.tomato.live.exception.ApiException;
import com.tomato.live.repository.*;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lock order everywhere: order row, then rider rows (ascending id), then offers.
 * active_load counts live offer reservations plus active assignments.
 */
@Service
public class DispatchService {
    private final OrderRepository orders;
    private final RiderRepository riders;
    private final RiderOfferRepository offers;
    private final RiderAssignmentRepository assignments;
    private final RestaurantRepository restaurants;
    private final OutboxEventRepository outbox;
    private final LocationService locations;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final long offerTimeout;
    private final long cooldown;

    public DispatchService(OrderRepository orders, RiderRepository riders, RiderOfferRepository offers,
                           RiderAssignmentRepository assignments, RestaurantRepository restaurants,
                           OutboxEventRepository outbox, LocationService locations,
                           ApplicationEventPublisher events, Clock clock,
                           @Value("${app.dispatch.offer-timeout-seconds}") long offerTimeout,
                           @Value("${app.dispatch.reoffer-cooldown-seconds}") long cooldown) {
        this.orders = orders;
        this.riders = riders;
        this.offers = offers;
        this.assignments = assignments;
        this.restaurants = restaurants;
        this.outbox = outbox;
        this.locations = locations;
        this.events = events;
        this.clock = clock;
        this.offerTimeout = offerTimeout;
        this.cooldown = cooldown;
    }

    /** Writes the outbox row inside the caller's transaction. */
    @Transactional
    public void enqueue(UUID orderId) {
        OutboxEvent e = new OutboxEvent();
        e.id = UUID.randomUUID();
        e.orderId = orderId;
        e.createdAt = clock.instant();
        outbox.save(e);
    }

    /** Idempotent: creates at most one live offer per order. */
    @Transactional
    public void dispatch(UUID orderId) {
        Order order = orders.lockById(orderId).orElse(null);
        if (order == null || order.status != OrderStatus.READY || order.assignedRiderId != null
                || !offers.pendingRiderIds(orderId).isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        Restaurant from = restaurants.findById(order.restaurantId).orElseThrow();
        Set<UUID> tried = new HashSet<>(offers.riderIdsOfferedSince(orderId, now.minusSeconds(cooldown)));
        for (UUID riderId : locations.nearbyOnline(from.lat, from.lng)) {
            if (tried.contains(riderId)) continue;
            Rider rider = riders.lockIfAvailable(riderId).orElse(null);
            if (rider == null) continue;
            rider.activeLoad++;
            RiderOffer offer = new RiderOffer();
            offer.id = UUID.randomUUID();
            offer.orderId = orderId;
            offer.riderId = riderId;
            offer.status = OfferStatus.PENDING;
            offer.createdAt = now;
            offer.expiresAt = now.plusSeconds(offerTimeout);
            offers.save(offer);
            order.nextDispatchAt = offer.expiresAt.plusSeconds(5);
            return;
        }
        order.nextDispatchAt = now.plusSeconds(5);
    }

    /** Recovers orders that found no rider or whose queue message was lost. */
    @Transactional
    public void requeueDue() {
        Instant now = clock.instant();
        for (Order order : orders.lockDueForDispatch(now)) {
            order.nextDispatchAt = now.plusSeconds(30);
            enqueue(order.id);
        }
    }

    public List<UUID> expiredOfferIds() {
        return offers.expiredIds(clock.instant());
    }

    @Transactional
    public void expire(UUID offerId) {
        UUID orderId = offers.orderIdById(offerId).orElse(null);
        if (orderId == null) return;
        orders.lockById(orderId).orElseThrow();
        offers.pendingForOrder(orderId).stream()
                .filter(o -> o.id.equals(offerId) && !o.expiresAt.isAfter(clock.instant()))
                .findFirst()
                .ifPresent(o -> {
                    riders.lockById(o.riderId).orElseThrow().release();
                    o.status = OfferStatus.EXPIRED;
                    enqueue(orderId);
                });
    }

    @Transactional
    public void reject(UUID riderId, UUID offerId) {
        UUID orderId = offers.orderIdOf(offerId, riderId).orElseThrow(() -> ApiException.notFound("Offer"));
        orders.lockById(orderId).orElseThrow();
        Rider rider = riders.lockById(riderId).orElseThrow();
        RiderOffer offer = offers.findById(offerId).orElseThrow();
        requireLive(offer);
        offer.status = OfferStatus.REJECTED;
        rider.release();
        enqueue(orderId);
    }

    @Transactional
    public void accept(UUID riderId, UUID offerId) {
        UUID orderId = offers.orderIdOf(offerId, riderId).orElseThrow(() -> ApiException.notFound("Offer"));
        Order order = orders.lockById(orderId).orElseThrow();
        SortedSet<UUID> involved = new TreeSet<>(offers.pendingRiderIds(orderId));
        involved.add(riderId);
        Map<UUID, Rider> locked = new HashMap<>();
        involved.forEach(id -> locked.put(id, riders.lockById(id).orElseThrow()));

        RiderOffer offer = offers.findById(offerId).orElseThrow();
        requireLive(offer);
        if (order.status != OrderStatus.READY || order.assignedRiderId != null
                || assignments.forOrder(orderId).isPresent()) {
            throw ApiException.conflict("ORDER_UNAVAILABLE", "This order can no longer be assigned.");
        }
        Rider rider = locked.get(riderId);
        if (!locations.isOnline(riderId)) {
            throw ApiException.conflict("RIDER_OFFLINE", "Send a location update before accepting.");
        }
        if (rider.activeLoad < 1 || rider.activeLoad > rider.capacity) {
            throw ApiException.conflict("CAPACITY_CONFLICT", "No capacity is reserved for this offer.");
        }
        Instant now = clock.instant();
        RiderAssignment a = new RiderAssignment();
        a.id = UUID.randomUUID();
        a.orderId = orderId;
        a.riderId = riderId;
        a.status = AssignmentStatus.ACTIVE;
        a.assignedAt = now;
        assignments.save(a);
        offer.status = OfferStatus.ACCEPTED;
        for (RiderOffer other : offers.pendingForOrder(orderId)) {
            if (other.id.equals(offerId)) continue;
            other.status = OfferStatus.EXPIRED;
            locked.get(other.riderId).release();
        }
        order.assignedRiderId = riderId;
        order.nextDispatchAt = null;
        order.updatedAt = now;
        events.publishEvent(new TrackingEvents.StatusChanged(orderId));
    }

    private void requireLive(RiderOffer offer) {
        if (offer.status == OfferStatus.EXPIRED || !clock.instant().isBefore(offer.expiresAt)) {
            throw ApiException.conflict("OFFER_EXPIRED", "This rider offer has expired.");
        }
        if (offer.status != OfferStatus.PENDING) {
            throw ApiException.conflict("OFFER_CLOSED", "This rider offer is no longer pending.");
        }
    }

    public Offers openOffers(UUID riderId) {
        return new Offers(offers.openForRider(riderId, clock.instant()).stream()
                .map(o -> new Offer(o.id, o.orderId)).toList());
    }

    /** Frees capacity when an order ends. The caller already holds the order lock. */
    @Transactional
    public void closeOrder(Order order, boolean delivered) {
        for (RiderOffer offer : offers.pendingForOrder(order.id)) {
            riders.lockById(offer.riderId).orElseThrow().release();
            offer.status = OfferStatus.EXPIRED;
        }
        assignments.forOrder(order.id)
                .filter(a -> a.status == AssignmentStatus.ACTIVE)
                .ifPresent(a -> {
                    riders.lockById(a.riderId).orElseThrow().release();
                    a.status = delivered ? AssignmentStatus.COMPLETED : AssignmentStatus.CANCELLED;
                    a.completedAt = clock.instant();
                });
        order.nextDispatchAt = null;
    }
}
