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
import com.tomato.live.entity.Role;

@RestController
@RequestMapping("/api/riders/{id}")
public class RiderController {
    private final LocationService locations;
    private final DispatchService dispatch;

    public RiderController(LocationService locations, DispatchService dispatch) {
        this.locations = locations;
        this.dispatch = dispatch;
    }

    @PostMapping("/location")
    public Map<String, String> location(@PathVariable UUID id, @AuthenticationPrincipal AuthUser user,
                                        @Valid @RequestBody Location req) {
        user.requireSelf(Role.RIDER, id);
        locations.update(id, req.lat(), req.lng());
        return Map.of("status", "ok");
    }

    @GetMapping("/offers")
    public Offers offers(@PathVariable UUID id, @AuthenticationPrincipal AuthUser user) {
        if (user.role() != Role.ADMIN) user.requireSelf(Role.RIDER, id);
        return dispatch.openOffers(id);
    }

    @PostMapping("/offers/{offerId}/accept")
    public Map<String, String> accept(@PathVariable UUID id, @PathVariable UUID offerId,
                                      @AuthenticationPrincipal AuthUser user) {
        user.requireSelf(Role.RIDER, id);
        dispatch.accept(id, offerId);
        return Map.of("status", "ACCEPTED");
    }

    @PostMapping("/offers/{offerId}/reject")
    public Map<String, String> reject(@PathVariable UUID id, @PathVariable UUID offerId,
                                      @AuthenticationPrincipal AuthUser user) {
        user.requireSelf(Role.RIDER, id);
        dispatch.reject(id, offerId);
        return Map.of("status", "REJECTED");
    }
}
