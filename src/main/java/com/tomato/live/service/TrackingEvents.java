package com.tomato.live.service;

import java.util.UUID;

/** Delivered to subscribers only after the publishing transaction commits. */
public final class TrackingEvents {
    private TrackingEvents() {
    }

    public record StatusChanged(UUID orderId) {
    }

    public record RiderMoved(UUID riderId) {
    }
}
