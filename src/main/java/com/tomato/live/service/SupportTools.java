
package com.tomato.live.service;

import com.tomato.live.dto.Responses.Tracking;
import com.tomato.live.entity.*;
import com.tomato.live.repository.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Component;

/** Read-only tools. The caller authorizes the order before any of them run. */
@Component
public class SupportTools {
    private final TrackingService tracking;
    private final RestaurantRepository restaurants;
    private final OrderEventRepository history;

    public SupportTools(
            TrackingService tracking,
            RestaurantRepository restaurants,
            OrderEventRepository history) {
        this.tracking = tracking;
        this.restaurants = restaurants;
        this.history = history;
    }

    public Map<String, Object> run(String tool, Order order) {
        Map<String, Object> out = new LinkedHashMap<>();

        switch (tool) {
            case "get_order_status" -> {
                out.put("order_id", order.id);
                out.put("status", order.status);
                out.put("created_at", order.createdAt);
                out.put("restaurant",
                        restaurants.findById(order.restaurantId)
                                .map(r -> r.name)
                                .orElse("Unknown"));
                out.put("payment_status", order.paymentStatus);
            }

            case "get_order_tracking" -> {
                Tracking t = tracking.tracking(order);
                out.put("status", t.status());
                out.put("rider_assigned", order.assignedRiderId != null);
                out.put("rider_location", t.riderLocation());
                out.put("eta_minutes", t.etaMinutes());
            }

            case "classify_delay" -> {
                List<OrderEvent> events = history.history(order.id);

                Instant stageSince = order.createdAt;
                if (!events.isEmpty()) {
                    OrderEvent latest = events.get(events.size() - 1);
                    if (latest.toStatus == order.status && latest.createdAt != null) {
                        stageSince = latest.createdAt;
                    }
                }

                long stageDurationSeconds = stageSince == null
                        ? 0
                        : Math.max(0, Duration.between(
                        stageSince, Instant.now()).getSeconds());

                out.put("reason", classify(order));
                out.put("current_status", order.status);
                out.put("stage_started_at", stageSince);
                out.put("stage_duration_seconds", stageDurationSeconds);

                out.put("events", events.stream().map(e -> {
                    Map<String, Object> event = new LinkedHashMap<>();
                    event.put("from_status", e.fromStatus);
                    event.put("to_status", e.toStatus);
                    event.put("at", e.createdAt);
                    return event;
                }).toList());
            }

            default -> out.put("error", "unknown tool");
        }

        return out;
    }

    public static String classify(Order order) {
        if (order.status == OrderStatus.DELIVERED
                || order.status == OrderStatus.CANCELLED) {
            return "UNKNOWN";
        }

        if (order.paymentStatus != PaymentStatus.SUCCEEDED) {
            return "PAYMENT";
        }

        return switch (order.status) {
            case PLACED, ACCEPTED -> "RESTAURANT_PREPARATION";
            case READY -> order.assignedRiderId == null
                    ? "RIDER_ASSIGNMENT" : "RIDER_TRAVEL";
            case PICKED_UP -> "RIDER_TRAVEL";
            default -> "UNKNOWN";
        };
    }
}
