package com.tomato.live.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.dto.Responses.PaymentAttemptResponse;
import com.tomato.live.dto.Responses.PaymentOverview;
import com.tomato.live.entity.*;
import com.tomato.live.exception.ApiException;
import com.tomato.live.repository.*;
import com.tomato.live.security.AuthUser;
import java.io.IOException;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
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

    @Transactional
    public PaymentAttemptResponse start(UUID orderId, AuthUser user) {
        user.require(Role.CUSTOMER);
        Order order = orders.lockById(orderId).orElseThrow(() -> ApiException.notFound("Order"));
        if (!user.id().equals(order.customerId)) throw ApiException.forbidden();
        if (order.status != OrderStatus.PLACED) {
            throw ApiException.conflict("ORDER_NOT_PAYABLE", "Only placed orders can start a payment.");
        }
        if (order.paymentStatus == PaymentStatus.SUCCEEDED) {
            throw ApiException.conflict("PAYMENT_ALREADY_SUCCEEDED", "This order has already been paid.");
        }

        Payment latest = payments.findFirstByOrderIdOrderByCreatedAtDescIdDesc(orderId).orElse(null);
        if (latest != null && latest.status == PaymentStatus.PENDING) {
            return PaymentAttemptResponse.of(latest);
        }

        Payment payment = new Payment();
        payment.id = UUID.randomUUID();
        payment.orderId = orderId;
        payment.providerPaymentId = "mock_" + UUID.randomUUID();
        payment.amount = order.total;
        payment.status = PaymentStatus.PENDING;
        payment.createdAt = clock.instant();
        if (latest != null && !payment.createdAt.isAfter(latest.createdAt.plusMillis(1))) {
            payment.createdAt = latest.createdAt.plusMillis(1);
        }
        return PaymentAttemptResponse.of(payments.saveAndFlush(payment));
    }

    @Transactional(readOnly = true)
    public PaymentOverview overview(UUID orderId, AuthUser user) {
        Order order = orders.findById(orderId).orElseThrow(() -> ApiException.notFound("Order"));
        boolean allowed = switch (user.role()) {
            case ADMIN -> true;
            case CUSTOMER -> user.id().equals(order.customerId);
            case RESTAURANT -> user.id().equals(order.restaurantId);
            case RIDER -> user.id().equals(order.assignedRiderId);
        };
        if (!allowed) throw ApiException.forbidden();
        List<PaymentAttemptResponse> attempts = payments.findByOrderIdOrderByCreatedAtDescIdDesc(orderId).stream()
                .map(PaymentAttemptResponse::of)
                .toList();
        return new PaymentOverview(orderId, order.paymentStatus, attempts);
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
        if (!"payment.succeeded".equals(type) && !"payment.failed".equals(type)) return "ignored";

        JsonNode data = root.path("data");
        JsonNode amountNode = data.path("amount");
        if (!amountNode.isNumber()) throw ApiException.badRequest("data.amount must be a number.");
        BigDecimal amount = amountNode.decimalValue();
        String reference = data.path("payment_reference").asText("");
        if (reference.isBlank()) throw ApiException.badRequest("data.payment_reference is required.");
        UUID orderId;
        try {
            orderId = UUID.fromString(data.path("order_id").asText(""));
        } catch (IllegalArgumentException e) {
            throw ApiException.notFound("Order");
        }
        Payment payment = payments.findByProviderPaymentId(reference)
                .orElseThrow(() -> ApiException.notFound("Payment"));
        if (!payment.orderId.equals(orderId)) throw ApiException.notFound("Payment");
        Order order = orders.lockById(orderId).orElseThrow(() -> ApiException.notFound("Order"));
        if (order.total.compareTo(amount) != 0 || payment.amount.compareTo(amount) != 0) {
            throw ApiException.badRequest("Payment amount does not match the order total.");
        }
        if (payment.status != PaymentStatus.PENDING) return "duplicate";

        if ("payment.failed".equals(type)) {
            payment.status = PaymentStatus.FAILED;
            return "processed";
        }
        if (order.paymentStatus == PaymentStatus.SUCCEEDED) {
            payment.status = PaymentStatus.FAILED;
            return "duplicate";
        }
        if (order.status == OrderStatus.CANCELLED) {
            payment.status = PaymentStatus.FAILED;
            return "processed";
        }

        payment.status = PaymentStatus.SUCCEEDED;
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
