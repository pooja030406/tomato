package com.tomato.live;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.tomato.live.dto.Responses.OrderResponse;
import com.tomato.live.entity.*;
import com.tomato.live.exception.ApiException;
import com.tomato.live.repository.*;
import com.tomato.live.security.AuthUser;
import com.tomato.live.service.DispatchService;
import com.tomato.live.service.OrderService;
import com.tomato.live.service.OrderStateMachine;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;

class OrderServiceTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    private OrderService service(OrderRepository orders) {
        return new OrderService(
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
    }

    @Test
    void customerHistoryUsesAuthenticatedIdAndMapsExistingOrderFields() {
        UUID customerId = UUID.randomUUID();
        Order newest = order(customerId, "10.50", OrderStatus.PLACED, PaymentStatus.PENDING,
                Instant.parse("2026-01-02T00:00:00Z"));
        Order oldest = order(customerId, "20.00", OrderStatus.DELIVERED, PaymentStatus.SUCCEEDED,
                Instant.parse("2026-01-01T00:00:00Z"));
        OrderRepository orders = mock(OrderRepository.class);
        when(orders.findByCustomerIdOrderByCreatedAtDescIdDesc(customerId)).thenReturn(List.of(newest, oldest));

        List<OrderResponse> result = service(orders).customerOrders(new AuthUser(customerId, Role.CUSTOMER));

        assertEquals(List.of(newest.id, oldest.id), result.stream().map(OrderResponse::id).toList());
        assertEquals(newest.createdAt, result.get(0).createdAt());
        assertEquals(new BigDecimal("10.50"), result.get(0).total());
        assertEquals(OrderStatus.PLACED, result.get(0).status());
        assertEquals(PaymentStatus.PENDING, result.get(0).paymentStatus());
        verify(orders).findByCustomerIdOrderByCreatedAtDescIdDesc(customerId);
    }

    @Test
    void nonCustomerCannotRequestCustomerHistory() {
        OrderRepository orders = mock(OrderRepository.class);
        ApiException exception = assertThrows(ApiException.class,
                () -> service(orders).customerOrders(new AuthUser(UUID.randomUUID(), Role.RESTAURANT)));

        assertEquals(403, exception.status.value());
        verifyNoInteractions(orders);
    }

    private static Order order(UUID customerId, String total, OrderStatus status,
                               PaymentStatus paymentStatus, Instant createdAt) {
        Order order = new Order();
        order.id = UUID.randomUUID();
        order.customerId = customerId;
        order.total = new BigDecimal(total);
        order.status = status;
        order.paymentStatus = paymentStatus;
        order.createdAt = createdAt;
        return order;
    }
}
