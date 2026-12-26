
package com.tomato.live;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.entity.*;
import com.tomato.live.exception.ApiException;
import com.tomato.live.repository.*;
import com.tomato.live.service.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class PaymentServiceTest {

    private final Clock clock =
            Clock.fixed(Instant.ofEpochSecond(1_000_000), ZoneOffset.UTC);

    private final byte[] body = (
            "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"data\":{}}"
    ).getBytes(StandardCharsets.UTF_8);

    private String hash() throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(body));
    }

    private String signature() {
        String t = "1000000";
        return "t=" + t + ",v1=" +
                HexFormat.of().formatHex(
                        WebhookSignature.sign("secret", t, body));
    }

    private PaymentService service(JdbcTemplate jdbc) {
        return new PaymentService(
                new WebhookSignature("secret", 300, clock),
                mock(OrderRepository.class),
                mock(PaymentRepository.class),
                jdbc,
                new ObjectMapper(),
                clock
        );
    }

    @Test
    void sameEventIdAndSamePayloadReturnsDuplicate() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        when(jdbc.queryForObject(
                anyString(), eq(String.class), any(Object[].class)))
                .thenReturn(hash());

        assertEquals("duplicate",
                service(jdbc).handle(signature(), body));
    }

    @Test
    void sameEventIdAndDifferentPayloadReturnsConflict() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        when(jdbc.queryForObject(
                anyString(), eq(String.class), any(Object[].class)))
                .thenReturn("different-payload-hash");

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service(jdbc).handle(signature(), body));

        assertEquals(409, exception.status.value());
        assertEquals("EVENT_ID_REUSED", exception.code);
    }
}
