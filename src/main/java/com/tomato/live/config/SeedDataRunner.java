package com.tomato.live.config;

import com.tomato.live.dto.Requests.MenuItemRequest;
import com.tomato.live.dto.Requests.RegisterRequest;
import com.tomato.live.entity.Role;
import com.tomato.live.repository.UserRepository;
import com.tomato.live.security.AuthUser;
import com.tomato.live.service.AuthService;
import com.tomato.live.service.RestaurantService;
import java.math.BigDecimal;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Local demo accounts, all with password "Password123!". Never enable in production. */
@Component
@ConditionalOnProperty(name = "app.seed-data-enabled", havingValue = "true")
public class SeedDataRunner implements ApplicationRunner {
    private final AuthService auth;
    private final RestaurantService restaurants;
    private final UserRepository users;

    public SeedDataRunner(AuthService auth, RestaurantService restaurants, UserRepository users) {
        this.auth = auth;
        this.restaurants = restaurants;
        this.users = users;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed("admin@tomato.local", Role.ADMIN, null);
        seed("customer@tomato.local", Role.CUSTOMER, null);
        seed("rider@tomato.local", Role.RIDER, null);
        var restaurant = seed("restaurant@tomato.local", Role.RESTAURANT, "Demo Kitchen");
        if (restaurant != null) {
            AuthUser owner = new AuthUser(restaurant.id, Role.RESTAURANT);
            restaurants.addMenuItem(restaurant.id, new MenuItemRequest("Paneer Thali", new BigDecimal("249.00"), true), owner);
            restaurants.addMenuItem(restaurant.id, new MenuItemRequest("Veg Biryani", new BigDecimal("199.00"), true), owner);
        }
    }

    private com.tomato.live.entity.User seed(String email, Role role, String name) {
        if (users.findByEmail(email).isPresent()) return null;
        return auth.create(new RegisterRequest(email, "Password123!", role, name, 25.242, 86.984));
    }
}
