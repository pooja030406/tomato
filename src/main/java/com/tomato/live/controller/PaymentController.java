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
import com.tomato.live.exception.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;

@RestController
public class PaymentController {
    private static final int MAX_BODY = 65536;
    private final PaymentService payments;

    public PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    /** Reads the raw stream so the signature covers exactly the bytes sent. */
    @PostMapping("/api/payments/webhook")
    public Map<String, String> webhook(@RequestHeader(value = "X-Signature", required = false) String signature,
                                       HttpServletRequest request) throws IOException {
        byte[] body = request.getInputStream().readNBytes(MAX_BODY + 1);
        if (body.length > MAX_BODY) throw ApiException.badRequest("Body is too large.");
        return Map.of("status", payments.handle(signature, body));
    }
}
