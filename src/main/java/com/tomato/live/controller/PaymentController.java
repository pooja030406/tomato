package com.tomato.live.controller;

import com.tomato.live.dto.Responses.*;
import com.tomato.live.security.AuthUser;
import com.tomato.live.service.MockPaymentProvider;
import com.tomato.live.service.PaymentService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import com.tomato.live.exception.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;

@RestController
public class PaymentController {
    private static final int MAX_BODY = 65536;
    private final PaymentService payments;
    private final MockPaymentProvider mockProvider;

    public PaymentController(PaymentService payments, MockPaymentProvider mockProvider) {
        this.payments = payments;
        this.mockProvider = mockProvider;
    }

    @PostMapping("/api/orders/{orderId}/payments")
    public PaymentAttemptResponse start(@PathVariable UUID orderId,
                                        @AuthenticationPrincipal AuthUser user,
                                        HttpServletRequest request) {
        PaymentAttemptResponse attempt = payments.start(orderId, user);
        mockProvider.process(attempt, request.getLocalPort());
        return attempt;
    }

    @GetMapping("/api/orders/{orderId}/payments")
    public PaymentOverview overview(@PathVariable UUID orderId, @AuthenticationPrincipal AuthUser user) {
        return payments.overview(orderId, user);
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
