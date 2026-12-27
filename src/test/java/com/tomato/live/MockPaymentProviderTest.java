package com.tomato.live;

import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.dto.Responses.PaymentAttemptResponse;
import com.tomato.live.entity.PaymentStatus;
import com.tomato.live.service.MockPaymentProvider;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class MockPaymentProviderTest {
    @Test
    void configuredOutcomeIsDeliveredAsSignedWebhookEvent() {
        assertOutcome("SUCCESS", "payment.succeeded");
        assertOutcome("FAILURE", "payment.failed");
    }

    @Test
    void rejectsUnknownOutcomeAndMissingWebhookSecret() {
        RestClient.Builder builder = RestClient.builder();
        assertThrows(IllegalStateException.class,
                () -> new MockPaymentProvider(builder, new ObjectMapper(), "secret", "PENDING"));
        assertThrows(IllegalStateException.class,
                () -> new MockPaymentProvider(builder, new ObjectMapper(), " ", "SUCCESS"));
    }

    private void assertOutcome(String configuredOutcome, String expectedEvent) {
        UUID orderId = UUID.randomUUID();
        PaymentAttemptResponse payment = new PaymentAttemptResponse(orderId, "mock_ref",
                PaymentStatus.PENDING, new BigDecimal("49.50"), Instant.now());
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://localhost:4321/api/payments/webhook"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Signature", matchesPattern("t=\\d{1,12},v1=[0-9a-f]{64}")))
                .andExpect(jsonPath("$.type", is(expectedEvent)))
                .andExpect(jsonPath("$.data.order_id", is(orderId.toString())))
                .andExpect(jsonPath("$.data.payment_reference", is("mock_ref")))
                .andRespond(withSuccess());

        new MockPaymentProvider(builder, new ObjectMapper(), "secret", configuredOutcome)
                .process(payment, 4321);

        server.verify();
    }
}
