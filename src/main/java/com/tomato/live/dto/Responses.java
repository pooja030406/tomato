package com.tomato.live.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.live.entity.Order;
import com.tomato.live.entity.OrderStatus;
import com.tomato.live.entity.PaymentStatus;
import com.tomato.live.entity.Payment;
import com.tomato.live.entity.Role;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class Responses {
    private Responses() {
    }

    public record AuthResponse(UUID id, Role role, String token) {
    }

    public record OrderResponse(UUID id, OrderStatus status, BigDecimal total,
                                @JsonProperty("payment_status") PaymentStatus paymentStatus,
                                @JsonProperty("restaurant_id") UUID restaurantId,
                                @JsonProperty("assigned_rider_id") UUID assignedRiderId,
                                @JsonProperty("created_at") Instant createdAt) {
        public static OrderResponse of(Order o) {
            return new OrderResponse(o.id, o.status, o.total, o.paymentStatus, o.restaurantId,
                    o.assignedRiderId, o.createdAt);
        }
    }

    public record PaymentAttemptResponse(
            @JsonProperty("order_id") UUID orderId,
            @JsonProperty("payment_reference") String paymentReference,
            PaymentStatus status,
            BigDecimal amount,
            @JsonProperty("created_at") Instant createdAt) {
        public static PaymentAttemptResponse of(Payment payment) {
            return new PaymentAttemptResponse(payment.orderId, payment.providerPaymentId, payment.status,
                    payment.amount, payment.createdAt);
        }
    }

    public record PaymentOverview(
            @JsonProperty("order_id") UUID orderId,
            @JsonProperty("payment_status") PaymentStatus paymentStatus,
            List<PaymentAttemptResponse> attempts) {
    }

    public record Offer(@JsonProperty("offer_id") UUID offerId, @JsonProperty("order_id") UUID orderId) {
    }

    public record Offers(List<Offer> offers) {
    }

    public record Actor(String id, String token) {
    }

    public record RiderActor(String id, String token, int capacity) {
    }

    public record Actors(List<RiderActor> riders, List<Actor> restaurants, List<Actor> customers) {
    }

    public record Point(double lat, double lng) {
    }

    public record Tracking(String orderId, OrderStatus status, Point riderLocation, Integer etaMinutes) {
    }

    public record Answer(String answer, @JsonProperty("order_id") UUID orderId, String source) {
    }
}
