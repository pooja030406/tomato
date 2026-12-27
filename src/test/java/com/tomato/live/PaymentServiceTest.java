package com.tomato.live;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.dto.Responses.PaymentAttemptResponse;
import com.tomato.live.entity.*;
import com.tomato.live.exception.ApiException;
import com.tomato.live.repository.*;
import com.tomato.live.security.AuthUser;
import com.tomato.live.service.*;
import org.springframework.context.ApplicationEventPublisher;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class PaymentServiceTest {
    private final Clock clock = Clock.fixed(Instant.ofEpochSecond(1_000_000), ZoneOffset.UTC);

    private PaymentService service(OrderRepository orders, PaymentRepository payments, JdbcTemplate jdbc) {
        return new PaymentService(new WebhookSignature("secret", 300, clock), orders, payments, jdbc,
                new ObjectMapper(), clock);
    }

    private String signature(byte[] body, String secret) {
        String timestamp = "1000000";
        return "t=" + timestamp + ",v1="
                + HexFormat.of().formatHex(WebhookSignature.sign(secret, timestamp, body));
    }

    private byte[] event(String eventId, String type, UUID orderId, String reference, String amount) {
        return ("{\"id\":\"" + eventId + "\",\"type\":\"" + type
                + "\",\"data\":{\"order_id\":\"" + orderId + "\",\"payment_reference\":\""
                + reference + "\",\"amount\":" + amount + "}}").getBytes(StandardCharsets.UTF_8);
    }

    private Order unpaidOrder(UUID customerId) {
        Order order = new Order();
        order.id = UUID.randomUUID();
        order.customerId = customerId;
        order.total = new java.math.BigDecimal("25.00");
        order.status = OrderStatus.PLACED;
        order.paymentStatus = PaymentStatus.PENDING;
        return order;
    }

    private Payment pendingPayment(Order order, String reference) {
        Payment payment = new Payment();
        payment.id = UUID.randomUUID();
        payment.orderId = order.id;
        payment.providerPaymentId = reference;
        payment.amount = order.total;
        payment.status = PaymentStatus.PENDING;
        payment.createdAt = clock.instant();
        return payment;
    }

    @Test
    void startsOneReferenceForPendingAttemptAndCreatesNewReferenceAfterFailure() {
        UUID customerId = UUID.randomUUID();
        Order order = unpaidOrder(customerId);
        OrderRepository orders = mock(OrderRepository.class);
        PaymentRepository payments = mock(PaymentRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(orders.lockById(order.id)).thenReturn(Optional.of(order));
        when(payments.findFirstByOrderIdOrderByCreatedAtDescIdDesc(order.id)).thenReturn(Optional.empty());
        when(payments.saveAndFlush(any(Payment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        PaymentService service = service(orders, payments, jdbc);
        AuthUser customer = new AuthUser(customerId, Role.CUSTOMER);
        PaymentAttemptResponse first = service.start(order.id, customer);
        Payment latest = pendingPayment(order, first.paymentReference());
        when(payments.findFirstByOrderIdOrderByCreatedAtDescIdDesc(order.id))
                .thenReturn(Optional.of(latest));
        PaymentAttemptResponse repeated = service.start(order.id, customer);
        latest.status = PaymentStatus.FAILED;
        PaymentAttemptResponse retry = service.start(order.id, customer);

        assertEquals(first.paymentReference(), repeated.paymentReference());
        assertNotEquals(first.paymentReference(), retry.paymentReference());
        assertEquals(PaymentStatus.PENDING, retry.status());
        verify(payments, times(2)).saveAndFlush(any(Payment.class));
    }

    @Test
    void signedSuccessUpdatesPaymentAndOrderOnlyAfterVerification() {
        UUID customerId = UUID.randomUUID();
        Order order = unpaidOrder(customerId);
        Payment payment = pendingPayment(order, "mock_ref");
        OrderRepository orders = mock(OrderRepository.class);
        PaymentRepository payments = mock(PaymentRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        byte[] body = event("evt_success", "payment.succeeded", order.id, "mock_ref", "25.00");
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1, 0);
        when(jdbc.queryForObject(anyString(), eq(String.class), any(Object[].class)))
                .thenReturn(HexFormat.of().formatHex(sha256(body)));
        when(payments.findByProviderPaymentId("mock_ref")).thenReturn(Optional.of(payment));
        when(orders.lockById(order.id)).thenReturn(Optional.of(order));

        assertEquals("processed", service(orders, payments, jdbc)
                .handle(signature(body, "secret"), body));
        assertEquals("duplicate", service(orders, payments, jdbc)
                .handle(signature(body, "secret"), body));
        assertEquals(PaymentStatus.SUCCEEDED, payment.status);
        assertEquals(PaymentStatus.SUCCEEDED, order.paymentStatus);
        assertEquals(OrderStatus.PLACED, order.status);
        verify(orders, times(1)).lockById(order.id);
    }

    @Test
    void failedPaymentStaysUnpaidAndDoesNotAdvanceTheOrder() {
        UUID customerId = UUID.randomUUID();
        Order order = unpaidOrder(customerId);
        Payment payment = pendingPayment(order, "mock_ref");
        OrderRepository orders = mock(OrderRepository.class);
        PaymentRepository payments = mock(PaymentRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(payments.findByProviderPaymentId("mock_ref")).thenReturn(Optional.of(payment));
        when(orders.lockById(order.id)).thenReturn(Optional.of(order));
        byte[] body = event("evt_failure", "payment.failed", order.id, "mock_ref", "25.00");

        assertEquals("processed", service(orders, payments, jdbc)
                .handle(signature(body, "secret"), body));
        assertEquals(PaymentStatus.FAILED, payment.status);
        assertEquals(PaymentStatus.PENDING, order.paymentStatus);
        assertEquals(OrderStatus.PLACED, order.status);
    }

    @Test
    void invalidSignatureCannotRecordOrApplyPayment() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        byte[] body = "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\"}"
                .getBytes(StandardCharsets.UTF_8);

        assertEquals(400, assertThrows(ApiException.class,
                () -> service(mock(OrderRepository.class), mock(PaymentRepository.class), jdbc)
                        .handle(signature(body, "wrong"), body)).status.value());
        verifyNoInteractions(jdbc);
    }

    @Test
    void unpaidOrderCannotBeAccepted() {
        UUID restaurantId = UUID.randomUUID();
        Order order = unpaidOrder(UUID.randomUUID());
        order.restaurantId = restaurantId;
        OrderRepository orders = mock(OrderRepository.class);
        when(orders.lockById(order.id)).thenReturn(Optional.of(order));
        OrderService orderService = new OrderService(
                orders,
                mock(OrderItemRepository.class),
                mock(OrderEventRepository.class),
                mock(MenuItemRepository.class),
                mock(RestaurantRepository.class),
                mock(DispatchService.class),
                new OrderStateMachine(),
                mock(JdbcTemplate.class),
                mock(ApplicationEventPublisher.class),
                clock);

        ApiException exception = assertThrows(ApiException.class,
                () -> orderService.changeStatus(order.id, OrderStatus.ACCEPTED,
                        new AuthUser(restaurantId, Role.RESTAURANT)));
        assertEquals(409, exception.status.value());
        assertEquals("PAYMENT_REQUIRED", exception.code);
        assertEquals(OrderStatus.PLACED, order.status);
    }

    @Test
    void sameEventAndPayloadIsIdempotentAndReusedIdWithDifferentPayloadConflicts() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        byte[] body = "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"data\":{}}"
                .getBytes(StandardCharsets.UTF_8);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        when(jdbc.queryForObject(anyString(), eq(String.class), any(Object[].class)))
                .thenReturn(HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(body)));
        PaymentService service = service(mock(OrderRepository.class), mock(PaymentRepository.class), jdbc);
        assertEquals("duplicate", service.handle(signature(body, "secret"), body));

        when(jdbc.queryForObject(anyString(), eq(String.class), any(Object[].class)))
                .thenReturn("different-payload-hash");
        ApiException exception = assertThrows(ApiException.class,
                () -> service.handle(signature(body, "secret"), body));
        assertEquals(409, exception.status.value());
        assertEquals("EVENT_ID_REUSED", exception.code);
    }

    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
