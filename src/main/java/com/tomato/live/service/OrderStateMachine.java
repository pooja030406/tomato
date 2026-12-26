package com.tomato.live.service;

import com.tomato.live.entity.OrderStatus;
import com.tomato.live.entity.Role;
import com.tomato.live.exception.ApiException;
import org.springframework.stereotype.Component;

@Component
public class OrderStateMachine {

    /** Ownership is checked by the caller; this validates the transition, then the role. */
    public void check(OrderStatus from, OrderStatus to, Role role) {
        boolean legal = switch (from) {
            case PLACED -> to == OrderStatus.ACCEPTED || to == OrderStatus.CANCELLED;
            case ACCEPTED -> to == OrderStatus.READY || to == OrderStatus.CANCELLED;
            case READY -> to == OrderStatus.PICKED_UP || to == OrderStatus.CANCELLED;
            case PICKED_UP -> to == OrderStatus.DELIVERED;
            case DELIVERED, CANCELLED -> false;
        };
        if (!legal) {
            throw ApiException.conflict("ILLEGAL_TRANSITION", "Cannot move an order from " + from + " to " + to + ".");
        }
        boolean allowed = role == Role.ADMIN || switch (to) {
            case ACCEPTED, READY -> role == Role.RESTAURANT;
            case PICKED_UP, DELIVERED -> role == Role.RIDER;
            case CANCELLED -> role == Role.RESTAURANT || (role == Role.CUSTOMER && from == OrderStatus.PLACED);
            case PLACED -> false;
        };
        if (!allowed) throw ApiException.forbidden();
    }
}
