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

@RestController
public class SupportController {
    private final SupportService support;

    public SupportController(SupportService support) {
        this.support = support;
    }

    @PostMapping("/api/support/ask")
    public Answer ask(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody AskRequest req) {
        return support.ask(req, user);
    }
}
