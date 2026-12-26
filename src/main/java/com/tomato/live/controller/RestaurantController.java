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
import com.tomato.live.entity.MenuItem;
import com.tomato.live.entity.Restaurant;

@RestController
@RequestMapping("/api/restaurants")
public class RestaurantController {
    private final RestaurantService restaurants;

    public RestaurantController(RestaurantService restaurants) {
        this.restaurants = restaurants;
    }

    @GetMapping
    public List<Restaurant> list(@RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "20") int size) {
        return restaurants.list(page, size);
    }

    @GetMapping("/{id}")
    public Restaurant get(@PathVariable UUID id) {
        return restaurants.get(id);
    }

    @PutMapping("/{id}")
    public Restaurant update(@PathVariable UUID id, @AuthenticationPrincipal AuthUser user,
                             @Valid @RequestBody RestaurantRequest req) {
        return restaurants.update(id, req, user);
    }

    @GetMapping("/{id}/menu")
    public List<MenuItem> menu(@PathVariable UUID id) {
        return restaurants.menu(id);
    }

    @PostMapping("/{id}/menu")
    @ResponseStatus(HttpStatus.CREATED)
    public MenuItem addItem(@PathVariable UUID id, @AuthenticationPrincipal AuthUser user,
                            @Valid @RequestBody MenuItemRequest req) {
        return restaurants.addMenuItem(id, req, user);
    }

    @PutMapping("/{id}/menu/{itemId}")
    public MenuItem updateItem(@PathVariable UUID id, @PathVariable UUID itemId,
                               @AuthenticationPrincipal AuthUser user, @Valid @RequestBody MenuItemRequest req) {
        return restaurants.updateMenuItem(id, itemId, req, user);
    }

    @GetMapping("/{id}/orders")
    public List<OrderResponse> orders(@PathVariable UUID id, @AuthenticationPrincipal AuthUser user) {
        return restaurants.orders(id, user);
    }
}
