package com.tomato.live.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.live.entity.OrderStatus;
import com.tomato.live.entity.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public final class Requests {
    private Requests() {
    }

    public record RegisterRequest(@NotBlank @Email String email, @NotBlank @Size(min = 8, max = 72) String password,
                                  @NotNull Role role, @Size(max = 200) String name,
                                  @DecimalMin("-90") @DecimalMax("90") Double lat,
                                  @DecimalMin("-180") @DecimalMax("180") Double lng) {
    }

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {
    }

    public record Location(@NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
                           @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {
    }

    /** Either menu_item_id (server price) or name + unit_price. */
    public record Item(@JsonProperty("menu_item_id") @JsonAlias("menuItemId") UUID menuItemId,
                       @Size(max = 200) String name, @NotNull @Min(1) @Max(100) Integer quantity,
                       @JsonProperty("unit_price") @JsonAlias({"unitPrice", "price"})
                       @DecimalMin("0.01") @Digits(integer = 7, fraction = 2) BigDecimal unitPrice) {
    }

    public record CreateOrderRequest(
            @JsonProperty("restaurant_id") @JsonAlias("restaurantId") @NotNull UUID restaurantId,
            @NotEmpty @Size(max = 50) List<@NotNull @Valid Item> items,
            @JsonProperty("delivery_location") @JsonAlias("deliveryLocation") @Valid Location deliveryLocation) {
    }

    public record StatusRequest(@NotNull OrderStatus status) {
    }

    public record RestaurantRequest(@NotBlank @Size(max = 200) String name,
                                    @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
                                    @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {
    }

    public record MenuItemRequest(@NotBlank @Size(max = 200) String name,
                                  @NotNull @DecimalMin("0.01") @Digits(integer = 7, fraction = 2) BigDecimal price,
                                  Boolean available) {
    }

    public record ActorsRequest(@NotNull @Min(0) @Max(1000) Integer riders,
                                @NotNull @Min(0) @Max(100) Integer restaurants,
                                @NotNull @Min(0) @Max(2000) Integer customers,
                                @NotNull @Valid Location near,
                                @JsonProperty("rider_capacity") @NotNull @Min(1) @Max(20) Integer riderCapacity) {
    }

    public record AskRequest(@JsonProperty("order_id") @NotNull UUID orderId,
                             @NotBlank @Size(max = 1000) String question) {
    }
}
