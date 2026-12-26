package com.tomato.live.security;

import com.tomato.live.entity.Role;
import com.tomato.live.exception.ApiException;
import java.util.UUID;

public record AuthUser(UUID id, Role role) {
    public void require(Role... allowed) {
        for (Role r : allowed) {
            if (r == role) return;
        }
        throw ApiException.forbidden();
    }

    /** Caller must be exactly this actor with this role. */
    public void requireSelf(Role expected, UUID actorId) {
        if (role != expected || !id.equals(actorId)) throw ApiException.forbidden();
    }
}
