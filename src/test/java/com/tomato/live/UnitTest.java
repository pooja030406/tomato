package com.tomato.live;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.entity.*;
import com.tomato.live.exception.ApiException;
import com.tomato.live.service.*;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class UnitTest {
    private final OrderStateMachine machine = new OrderStateMachine();
    private final Clock clock = Clock.fixed(Instant.ofEpochSecond(1_000_000), ZoneOffset.UTC);
    private final WebhookSignature signature = new WebhookSignature("secret", 300, clock);
    private final byte[] body = "{\"id\":\"evt_1\"}".getBytes(StandardCharsets.UTF_8);

    private String header(long t, String secret) {
        return "t=" + t + ",v1=" + HexFormat.of().formatHex(WebhookSignature.sign(secret, Long.toString(t), body));
    }

    @Test
    void stateMachineAllowsOnlyLegalRoleAwareTransitions() {
        assertDoesNotThrow(() -> machine.check(OrderStatus.PLACED, OrderStatus.ACCEPTED, Role.RESTAURANT));
        assertDoesNotThrow(() -> machine.check(OrderStatus.READY, OrderStatus.PICKED_UP, Role.RIDER));
        assertEquals(409, assertThrows(ApiException.class,
                () -> machine.check(OrderStatus.PLACED, OrderStatus.DELIVERED, Role.ADMIN)).status.value());
        assertEquals(403, assertThrows(ApiException.class,
                () -> machine.check(OrderStatus.ACCEPTED, OrderStatus.READY, Role.CUSTOMER)).status.value());
    }

    @Test
    void signatureAcceptsValidAndRejectsBadOrStale() {
        assertDoesNotThrow(() -> signature.verify(header(1_000_000, "secret"), body));
        assertThrows(ApiException.class, () -> signature.verify(header(1_000_000, "wrong"), body));
        assertThrows(ApiException.class, () -> signature.verify(header(999_000, "secret"), body));
        assertThrows(ApiException.class, () -> signature.verify("garbage", body));
        assertThrows(ApiException.class, () -> signature.verify(null, body));
    }

    @Test
    void distanceAndEta() {
        assertEquals(111.19, Geo.distanceKm(0, 0, 1, 0), 0.1);
        assertEquals(1, Geo.etaMinutes(0, 20));
        assertEquals(30, Geo.etaMinutes(10, 20));
    }

    @Test
    void groundingRejectsInventedFacts() {
        assertFalse(Grounding.consistent("It has been delivered.", OrderStatus.READY, null));
        assertFalse(Grounding.consistent("It was picked up.", OrderStatus.READY, null));
        assertFalse(Grounding.consistent("Arriving in 5 minutes.", OrderStatus.PICKED_UP, 12));
        assertTrue(Grounding.consistent("Picked up, about 12 minutes.", OrderStatus.PICKED_UP, 12));
    }

    @Test
    void delayClassificationDetectsPaymentDelay() {
        Order order = new Order();
        order.status = OrderStatus.PLACED;
        order.paymentStatus = PaymentStatus.PENDING;

        assertEquals("PAYMENT", SupportTools.classify(order));
    }

    @Test
    void delayClassificationDetectsRestaurantPreparation() {
        Order order = new Order();
        order.status = OrderStatus.ACCEPTED;
        order.paymentStatus = PaymentStatus.SUCCEEDED;

        assertEquals("RESTAURANT_PREPARATION", SupportTools.classify(order));
    }

    @Test
    void delayClassificationDetectsRiderAssignmentAndTravel() {
        Order order = new Order();
        order.status = OrderStatus.READY;
        order.paymentStatus = PaymentStatus.SUCCEEDED;

        assertEquals("RIDER_ASSIGNMENT", SupportTools.classify(order));

        order.assignedRiderId = java.util.UUID.randomUUID();

        assertEquals("RIDER_TRAVEL", SupportTools.classify(order));
    }

}
