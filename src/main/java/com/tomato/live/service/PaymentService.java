package com.tomato.live.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.entity.*;
import com.tomato.live.exception.ApiException;
import com.tomato.live.repository.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentService {
    private final WebhookSignature signature;
    private final OrderRepository orders;
    private final PaymentRepository payments;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;

    public PaymentService(WebhookSignature signature, OrderRepository orders, PaymentRepository payments,
                          JdbcTemplate jdbc, ObjectMapper mapper, Clock clock) {
        this.signature = signature;
        this.orders = orders;
        this.payments = payments;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** Returns "processed", "duplicate" or "ignored". */
    @Transactional
    public String handle(String header, byte[] body) {
        signature.verify(header, body);
        JsonNode root;
        try {
            root = mapper.readTree(body);
        } catch (IOException e) {
            throw ApiException.badRequest("Body is not valid JSON.");
        }
        String eventId = root.path("id").asText("");
        String type = root.path("type").asText("");
        if (eventId.isBlank() || eventId.length() > 255 || type.isBlank() || type.length() > 100) {
            throw ApiException.badRequest("Event id and type are required.");
        }
        String payloadHash = sha256(body);

        if (jdbc.update(
                "insert into webhook_events(event_id, type, payload_hash) values (?,?,?) on conflict do nothing",
                eventId, type, payloadHash) == 0) {

            String existingHash = jdbc.queryForObject(
                    "select payload_hash from webhook_events where event_id = ?",
                    String.class,
                    eventId);

            if (!payloadHash.equals(existingHash)) {
                throw ApiException.conflict(
                        "EVENT_ID_REUSED",
                        "Event ID was already used with a different payload.");
            }

            return "duplicate";
        }
        if (!"payment.succeeded".equals(type)) return "ignored";

        JsonNode amountNode = root.path("data").path("amount");
        if (!amountNode.isNumber()) throw ApiException.badRequest("data.amount must be a number.");
        BigDecimal amount = amountNode.decimalValue();
        UUID orderId;
        try {
            orderId = UUID.fromString(root.path("data").path("order_id").asText(""));
        } catch (IllegalArgumentException e) {
            throw ApiException.notFound("Order");
        }
        Order order = orders.lockById(orderId).orElseThrow(() -> ApiException.notFound("Order"));
        if (order.total.compareTo(amount) != 0) {
            throw ApiException.badRequest("Payment amount does not match the order total.");
        }
        if (order.paymentStatus == PaymentStatus.SUCCEEDED) return "duplicate";
        if (order.status == OrderStatus.CANCELLED) {
            throw ApiException.conflict("ORDER_CANCELLED", "The order is cancelled.");
        }
        Payment p = new Payment();
        p.id = UUID.randomUUID();
        p.orderId = orderId;
        p.providerPaymentId = eventId;
        p.amount = order.total;
        p.status = "SUCCEEDED";
        p.createdAt = clock.instant();
        payments.save(p);
        order.paymentStatus = PaymentStatus.SUCCEEDED;
        order.updatedAt = clock.instant();
        return "processed";
    }

    private static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
