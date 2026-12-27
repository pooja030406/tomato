package com.tomato.live.controller;

import com.tomato.live.dto.Requests.*;
import com.tomato.live.dto.Responses.*;
import com.tomato.live.security.AuthUser;
import com.tomato.live.service.*;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderService orders;
    private final TrackingService tracking;

    public OrderController(OrderService orders, TrackingService tracking) {
        this.orders = orders;
        this.tracking = tracking;
    }

    @PostMapping
    public ResponseEntity<OrderResponse> create(@AuthenticationPrincipal AuthUser user,
                                                @RequestHeader("Idempotency-Key") String key,
                                                @Valid @RequestBody CreateOrderRequest req) {
        OrderService.Created result = orders.create(user, key, req);
        return ResponseEntity.status(result.replay() ? HttpStatus.OK : HttpStatus.CREATED).body(result.order());
    }

    @GetMapping("/my-orders")
    public List<OrderResponse> myOrders(@AuthenticationPrincipal AuthUser user) {
        return orders.customerOrders(user);
    }

    @GetMapping("/{id}")
    public OrderResponse get(@PathVariable UUID id, @AuthenticationPrincipal AuthUser user) {
        return OrderResponse.of(orders.authorized(id, user));
    }

    @PostMapping("/{id}/status")
    public OrderResponse status(@PathVariable UUID id, @AuthenticationPrincipal AuthUser user,
                                @Valid @RequestBody StatusRequest req) {
        return orders.changeStatus(id, req.status(), user);
    }

    @GetMapping(value = "/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter track(@PathVariable UUID id, @AuthenticationPrincipal AuthUser user) {
        return tracking.subscribe(id, user);
    }
}
