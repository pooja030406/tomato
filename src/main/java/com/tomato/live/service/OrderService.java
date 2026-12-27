package com.tomato.live.service;

import com.tomato.live.dto.Requests.CreateOrderRequest;
import com.tomato.live.dto.Requests.Item;
import com.tomato.live.dto.Responses.OrderResponse;
import com.tomato.live.entity.*;
import com.tomato.live.exception.ApiException;
import com.tomato.live.repository.*;
import com.tomato.live.security.AuthUser;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {
    public record Created(OrderResponse order, boolean replay) {
    }

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final OrderEventRepository history;
    private final MenuItemRepository menu;
    private final RestaurantRepository restaurants;
    private final DispatchService dispatch;
    private final OrderStateMachine machine;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public OrderService(OrderRepository orders, OrderItemRepository items, OrderEventRepository history,
                        MenuItemRepository menu, RestaurantRepository restaurants, DispatchService dispatch,
                        OrderStateMachine machine, JdbcTemplate jdbc, ApplicationEventPublisher events, Clock clock) {
        this.orders = orders;
        this.items = items;
        this.history = history;
        this.menu = menu;
        this.restaurants = restaurants;
        this.dispatch = dispatch;
        this.machine = machine;
        this.jdbc = jdbc;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public Created create(AuthUser user, String key, CreateOrderRequest req) {
        user.require(Role.CUSTOMER);
        if (key == null || key.isBlank() || key.length() > 200) {
            throw ApiException.badRequest("Idempotency-Key must be 1 to 200 characters.");
        }
        UUID id = UUID.randomUUID();
        // A concurrent duplicate blocks on the primary key until the first request commits.
        int inserted = jdbc.update("insert into idempotency_records(customer_id, idempotency_key, order_id) "
                + "values (?,?,?) on conflict do nothing", user.id(), key, id);
        if (inserted == 0) {
            UUID existing = jdbc.queryForObject("select order_id from idempotency_records "
                    + "where customer_id = ? and idempotency_key = ?", UUID.class, user.id(), key);
            return new Created(OrderResponse.of(orders.findById(existing).orElseThrow()), true);
        }
        Restaurant restaurant = restaurants.findById(req.restaurantId())
                .orElseThrow(() -> ApiException.notFound("Restaurant"));
        List<OrderItem> lines = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Item item : req.items()) {
            OrderItem line = line(id, restaurant.id, item);
            total = total.add(line.unitPrice.multiply(BigDecimal.valueOf(line.quantity)));
            lines.add(line);
        }
        Instant now = clock.instant();
        Order o = new Order();
        o.id = id;
        o.customerId = user.id();
        o.restaurantId = restaurant.id;
        o.status = OrderStatus.PLACED;
        o.paymentStatus = PaymentStatus.PENDING;
        o.total = total.setScale(2);
        o.deliveryLat = req.deliveryLocation() == null ? restaurant.lat : req.deliveryLocation().lat();
        o.deliveryLng = req.deliveryLocation() == null ? restaurant.lng : req.deliveryLocation().lng();
        o.createdAt = now;
        o.updatedAt = now;
        o = orders.saveAndFlush(o);
        items.saveAll(lines);
        record(id, user.id(), null, OrderStatus.PLACED);
        return new Created(OrderResponse.of(o), false);
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> customerOrders(AuthUser user) {
        user.require(Role.CUSTOMER);
        return orders.findByCustomerIdOrderByCreatedAtDescIdDesc(user.id()).stream()
                .map(OrderResponse::of)
                .toList();
    }

    private OrderItem line(UUID orderId, UUID restaurantId, Item item) {
        OrderItem line = new OrderItem();
        line.id = UUID.randomUUID();
        line.orderId = orderId;
        line.quantity = item.quantity();
        if (item.menuItemId() != null) {
            MenuItem m = menu.findById(item.menuItemId())
                    .filter(x -> x.restaurantId.equals(restaurantId) && x.available)
                    .orElseThrow(() -> ApiException.badRequest("Menu item is not available at this restaurant."));
            line.name = m.name;
            line.unitPrice = m.price;
        } else {
            if (item.name() == null || item.name().isBlank() || item.unitPrice() == null) {
                throw ApiException.badRequest("Each item needs menu_item_id, or name and unit_price.");
            }
            line.name = item.name();
            line.unitPrice = item.unitPrice();
        }
        return line;
    }

    /** Loads an order the caller is allowed to read. */
    public Order authorized(UUID orderId, AuthUser user) {
        Order o = orders.findById(orderId).orElseThrow(() -> ApiException.notFound("Order"));
        checkAccess(o, user);
        return o;
    }

    private void checkAccess(Order o, AuthUser user) {
        boolean ok = switch (user.role()) {
            case ADMIN -> true;
            case CUSTOMER -> user.id().equals(o.customerId);
            case RESTAURANT -> user.id().equals(o.restaurantId);
            case RIDER -> user.id().equals(o.assignedRiderId);
        };
        if (!ok) throw ApiException.forbidden();
    }

    @Transactional
    public OrderResponse changeStatus(UUID orderId, OrderStatus target, AuthUser user) {
        Order o = orders.lockById(orderId).orElseThrow(() -> ApiException.notFound("Order"));
        checkAccess(o, user);
        machine.check(o.status, target, user.role());
        if (target == OrderStatus.ACCEPTED && o.paymentStatus != PaymentStatus.SUCCEEDED) {
            throw ApiException.conflict("PAYMENT_REQUIRED", "Payment must succeed before the order is accepted.");
        }
        if (target == OrderStatus.PICKED_UP && o.assignedRiderId == null) {
            throw ApiException.conflict("NO_RIDER", "No rider has been assigned yet.");
        }
        OrderStatus from = o.status;
        o.status = target;
        o.updatedAt = clock.instant();
        if (target == OrderStatus.READY) {
            o.nextDispatchAt = clock.instant().plusSeconds(30);
            dispatch.enqueue(o.id);
        }
        if (target == OrderStatus.DELIVERED || target == OrderStatus.CANCELLED) {
            dispatch.closeOrder(o, target == OrderStatus.DELIVERED);
        }
        record(o.id, user.id(), from, target);
        events.publishEvent(new TrackingEvents.StatusChanged(o.id));
        return OrderResponse.of(o);
    }

    private void record(UUID orderId, UUID actor, OrderStatus from, OrderStatus to) {
        OrderEvent e = new OrderEvent();
        e.id = UUID.randomUUID();
        e.orderId = orderId;
        e.actorId = actor;
        e.fromStatus = from;
        e.toStatus = to;
        e.createdAt = clock.instant();
        history.save(e);
    }
}
