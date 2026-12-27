package com.tomato.live.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.dto.Responses.PaymentAttemptResponse;
import com.tomato.live.exception.ApiException;
import java.time.Instant;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class MockPaymentProvider {
    private enum Outcome { SUCCESS, FAILURE }

    private final RestClient restClient;
    private final ObjectMapper mapper;
    private final String secret;
    private final Outcome outcome;

    public MockPaymentProvider(RestClient.Builder builder, ObjectMapper mapper,
                               @Value("${app.webhook.secret}") String secret,
                               @Value("${app.mock-payment.outcome}") String outcome) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("PAYMENT_WEBHOOK_SECRET must be set for mock payments.");
        }
        this.restClient = builder.build();
        this.mapper = mapper;
        this.secret = secret;
        try {
            this.outcome = Outcome.valueOf(outcome.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("MOCK_PAYMENT_OUTCOME must be SUCCESS or FAILURE.", e);
        }
    }

    public void process(PaymentAttemptResponse payment, int serverPort) {
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String eventType = outcome == Outcome.SUCCESS ? "payment.succeeded" : "payment.failed";
        byte[] body;
        try {
            body = mapper.writeValueAsBytes(Map.of(
                    "id", "evt_mock_" + UUID.randomUUID(),
                    "type", eventType,
                    "data", Map.of(
                            "order_id", payment.orderId(),
                            "payment_reference", payment.paymentReference(),
                            "amount", payment.amount())));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize mock payment webhook.", e);
        }
        String signature = "t=" + timestamp + ",v1="
                + java.util.HexFormat.of().formatHex(WebhookSignature.sign(secret, timestamp, body));
        try {
            restClient.post()
                    .uri("http://localhost:" + serverPort + "/api/payments/webhook")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Signature", signature)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "MOCK_PAYMENT_FAILED",
                    "The mock payment webhook could not be confirmed.");
        }
    }
}
