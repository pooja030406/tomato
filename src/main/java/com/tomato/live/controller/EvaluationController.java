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
public class EvaluationController {
    private final EvaluationService evaluation;

    public EvaluationController(EvaluationService evaluation) {
        this.evaluation = evaluation;
    }

    @PostMapping("/api/eval/actors")
    public Actors actors(@Valid @RequestBody ActorsRequest req) {
        return evaluation.create(req);
    }
}
