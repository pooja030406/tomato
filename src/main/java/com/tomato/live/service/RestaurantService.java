package com.tomato.live.service;

import com.tomato.live.dto.Requests.MenuItemRequest;
import com.tomato.live.dto.Requests.RestaurantRequest;
import com.tomato.live.dto.Responses.OrderResponse;
import com.tomato.live.entity.*;
import com.tomato.live.exception.ApiException;
import com.tomato.live.repository.*;
import com.tomato.live.security.AuthUser;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RestaurantService {
    private final RestaurantRepository restaurants;
    private final MenuItemRepository menu;
    private final OrderRepository orders;

    public RestaurantService(RestaurantRepository restaurants, MenuItemRepository menu, OrderRepository orders) {
        this.restaurants = restaurants;
        this.menu = menu;
        this.orders = orders;
    }

    public List<Restaurant> list(int page, int size) {
        return restaurants.findAll(PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)),
                Sort.by("name", "id"))).getContent();
    }

    public Restaurant get(UUID id) {
        return restaurants.findById(id).orElseThrow(() -> ApiException.notFound("Restaurant"));
    }

    @Transactional
    public Restaurant update(UUID id, RestaurantRequest req, AuthUser user) {
        requireOwner(id, user);
        Restaurant r = get(id);
        r.name = req.name();
        r.lat = req.lat();
        r.lng = req.lng();
        return r;
    }

    public List<MenuItem> menu(UUID id) {
        get(id);
        return menu.forRestaurant(id);
    }

    @Transactional
    public MenuItem addMenuItem(UUID restaurantId, MenuItemRequest req, AuthUser user) {
        requireOwner(restaurantId, user);
        get(restaurantId);
        MenuItem m = new MenuItem();
        m.id = UUID.randomUUID();
        m.restaurantId = restaurantId;
        apply(m, req);
        return menu.save(m);
    }

    @Transactional
    public MenuItem updateMenuItem(UUID restaurantId, UUID itemId, MenuItemRequest req, AuthUser user) {
        requireOwner(restaurantId, user);
        MenuItem m = menu.findById(itemId).filter(x -> x.restaurantId.equals(restaurantId))
                .orElseThrow(() -> ApiException.notFound("Menu item"));
        apply(m, req);
        return m;
    }

    public List<OrderResponse> orders(UUID restaurantId, AuthUser user) {
        requireOwner(restaurantId, user);
        return orders.forRestaurant(restaurantId).stream().map(OrderResponse::of).toList();
    }

    private static void apply(MenuItem m, MenuItemRequest req) {
        m.name = req.name();
        m.price = req.price();
        m.available = req.available() == null || req.available();
    }

    private static void requireOwner(UUID restaurantId, AuthUser user) {
        if (user.role() != Role.ADMIN) user.requireSelf(Role.RESTAURANT, restaurantId);
    }
}
