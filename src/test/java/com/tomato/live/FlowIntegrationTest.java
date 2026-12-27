package com.tomato.live;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.service.DispatchService;
import com.tomato.live.service.WebhookSignature;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.jwt.secret=test-secret-test-secret-test-secret-123",
        "app.webhook.secret=whsec_aiopen_r2_test",
        "app.mock-payment.outcome=SUCCESS",
        "app.eval-actors-enabled=true",
        "app.ai.api-key="
})
class FlowIntegrationTest {
    @Container @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");
    @Container @ServiceConnection(name = "redis")
    static GenericContainer<?> redisServer = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    @Container @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.1"));

    @LocalServerPort int port;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired DispatchService dispatch;

    private final HttpClient http = HttpClient.newHttpClient();

    record Res(int status, JsonNode body) {
    }

    record World(JsonNode actors, double lat) {
        String id(String kind, int i) {
            return actors.get(kind).get(i).get("id").asText();
        }

        String token(String kind, int i) {
            return actors.get(kind).get(i).get("token").asText();
        }
    }

    private HttpRequest.Builder request(String path, String token) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(20));
        if (token != null) b.header("Authorization", "Bearer " + token);
        return b;
    }

    private Res send(HttpRequest.Builder b) throws Exception {
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return new Res(r.statusCode(), r.body().isBlank() ? null : mapper.readTree(r.body()));
    }

    private Res get(String path, String token) throws Exception {
        return send(request(path, token).GET());
    }

    private Res post(String path, String token, String json, String... headers) throws Exception {
        HttpRequest.Builder b = request(path, token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        for (int i = 0; i < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        return send(b);
    }

    /** Each test gets its own region so riders from other tests are out of range. */
    private World world(double lat, int riders, int capacity) throws Exception {
        Res r = post("/api/eval/actors", null, """
                {"riders":%d,"restaurants":1,"customers":2,"near":{"lat":%s,"lng":86.984},"rider_capacity":%d}
                """.formatted(riders, lat, capacity));
        assertEquals(200, r.status());
        return new World(r.body(), lat);
    }

    private Res createOrder(World w, String key) throws Exception {
        return post("/api/orders", w.token("customers", 0), """
                {"restaurant_id":"%s","items":[{"name":"Thali","quantity":2,"unit_price":249.50}]}
                """.formatted(w.id("restaurants", 0)), "Idempotency-Key", key);
    }

    private Res pay(String orderId, String paymentReference, String amount, String eventId, String type, String secret)
            throws Exception {
        String body = """
                {"id":"%s","type":"%s","data":{"order_id":"%s","payment_reference":"%s","amount":%s}}"""
                .formatted(eventId, type, orderId, paymentReference, amount);
        String t = Long.toString(Instant.now().getEpochSecond());
        String mac = HexFormat.of().formatHex(
                WebhookSignature.sign(secret, t, body.getBytes(StandardCharsets.UTF_8)));
        return post("/api/payments/webhook", null, body, "X-Signature", "t=" + t + ",v1=" + mac);
    }

    private Res status(String orderId, String token, String status) throws Exception {
        return post("/api/orders/" + orderId + "/status", token, "{\"status\":\"" + status + "\"}");
    }

    private String readyOrder(World w) throws Exception {
        String id = createOrder(w, UUID.randomUUID().toString()).body().get("id").asText();
        assertEquals(200, post("/api/orders/" + id + "/payments", w.token("customers", 0), "").status());
        assertEquals("SUCCEEDED", get("/api/orders/" + id + "/payments", w.token("customers", 0))
                .body().get("payment_status").asText());
        assertEquals(200, status(id, w.token("restaurants", 0), "ACCEPTED").status());
        assertEquals(200, status(id, w.token("restaurants", 0), "READY").status());
        return id;
    }

    private void ping(World w, int rider, double latOffset) throws Exception {
        String lat = String.valueOf(restaurantLat(w) + latOffset);
        String lng = String.valueOf(jdbc.queryForObject("select lng from restaurants where id = ?::uuid",
                Double.class, w.id("restaurants", 0)));
        assertEquals(200, post("/api/riders/" + w.id("riders", rider) + "/location", w.token("riders", rider),
                "{\"lat\":" + lat + ",\"lng\":" + lng + "}").status());
    }

    private double restaurantLat(World w) {
        return jdbc.queryForObject("select lat from restaurants where id = ?::uuid", Double.class,
                w.id("restaurants", 0));
    }

    private JsonNode awaitOffer(World w, int rider) {
        return await().atMost(Duration.ofSeconds(30)).until(
                () -> get("/api/riders/" + w.id("riders", rider) + "/offers", w.token("riders", rider))
                        .body().get("offers"),
                offers -> !offers.isEmpty()).get(0);
    }

    private Res accept(World w, int rider, String offerId) throws Exception {
        return post("/api/riders/" + w.id("riders", rider) + "/offers/" + offerId + "/accept",
                w.token("riders", rider), "");
    }

    private int load(World w, int rider) {
        return jdbc.queryForObject("select active_load from riders where id = ?::uuid", Integer.class,
                w.id("riders", rider));
    }

    @Test
    void idempotencyStateMachineAndAuthorization() throws Exception {
        World w = world(10, 0, 1);
        Res first = createOrder(w, "k1");
        Res second = createOrder(w, "k1");
        assertEquals(201, first.status());
        assertEquals(200, second.status());
        String id = first.body().get("id").asText();
        assertEquals(id, second.body().get("id").asText());
        assertEquals(499.0, first.body().get("total").asDouble());
        assertEquals(1, jdbc.queryForObject("select count(*) from orders where customer_id = ?::uuid",
                Integer.class, w.id("customers", 0)));
        assertEquals(409, status(id, w.token("restaurants", 0), "DELIVERED").status());
        assertEquals(409, status(id, w.token("restaurants", 0), "ACCEPTED").status());
        assertEquals(403, get("/api/orders/" + id, w.token("customers", 1)).status());
        assertEquals(403, get("/api/orders/" + id + "/track", w.token("customers", 1)).status());
        assertEquals(401, get("/api/orders/" + id, null).status());
    }

    @Test
    void customerOrderHistoryIsAuthenticatedCustomerScopedAndNewestFirst() throws Exception {
        World w = world(18, 0, 1);
        assertEquals(401, get("/api/orders/my-orders", null).status());
        String olderId = createOrder(w, "history-old-" + UUID.randomUUID()).body().get("id").asText();
        String newerId = createOrder(w, "history-new-" + UUID.randomUUID()).body().get("id").asText();

        Res history = get("/api/orders/my-orders", w.token("customers", 0));
        JsonNode rows = history.body();

        assertEquals(200, history.status());
        assertEquals(2, rows.size());
        assertEquals(newerId, rows.get(0).get("id").asText());
        assertEquals(olderId, rows.get(1).get("id").asText());
        assertEquals("PLACED", rows.get(0).get("status").asText());
        assertEquals("PENDING", rows.get(0).get("payment_status").asText());
        assertEquals(499.0, rows.get(0).get("total").asDouble());
        assertTrue(rows.get(0).hasNonNull("created_at"));
        assertTrue(get("/api/orders/my-orders", w.token("customers", 1)).body().isEmpty());
        assertEquals(403, get("/api/orders/my-orders", w.token("restaurants", 0)).status());
    }

    @Test
    void webhookRejectsBadInputAndIgnoresReplay() throws Exception {
        World w = world(11, 0, 1);
        String id = createOrder(w, "k1").body().get("id").asText();
        String reference = "mock_manual_" + UUID.randomUUID();
        jdbc.update("insert into payments(id, order_id, provider_payment_id, amount, status, created_at) "
                        + "values (?::uuid, ?::uuid, ?, 499.00, 'PENDING', now())",
                UUID.randomUUID().toString(), id, reference);
        String event = "evt_" + UUID.randomUUID();
        assertEquals(400, pay(id, reference, "499.00", event, "payment.succeeded", "wrong").status());
        assertEquals(400, pay(id, reference, "1.00", event, "payment.succeeded", "whsec_aiopen_r2_test").status());
        assertEquals("processed", pay(id, reference, "499.00", event, "payment.succeeded", "whsec_aiopen_r2_test")
                .body().get("status").asText());
        assertEquals("duplicate", pay(id, reference, "499.00", event, "payment.succeeded", "whsec_aiopen_r2_test")
                .body().get("status").asText());
        assertEquals(1, jdbc.queryForObject("select count(*) from payments where order_id = ?::uuid",
                Integer.class, id));
    }

    @Test
    void mockCheckoutConfirmsPaymentAndRejectsAnotherAttemptAfterSuccess() throws Exception {
        World w = world(16, 0, 1);
        String id = createOrder(w, UUID.randomUUID().toString()).body().get("id").asText();

        Res started = post("/api/orders/" + id + "/payments", w.token("customers", 0), "");
        Res overview = get("/api/orders/" + id + "/payments", w.token("customers", 0));

        assertEquals(200, started.status());
        assertEquals("PENDING", started.body().get("status").asText());
        assertEquals("SUCCEEDED", overview.body().get("payment_status").asText());
        assertEquals("SUCCEEDED", overview.body().get("attempts").get(0).get("status").asText());
        assertTrue(overview.body().get("attempts").get(0).get("payment_reference").asText().startsWith("mock_"));
        assertEquals(409, post("/api/orders/" + id + "/payments", w.token("customers", 0), "").status());
        assertEquals(1, jdbc.queryForObject("select count(*) from payments where order_id = ?::uuid",
                Integer.class, id));
        assertEquals(200, status(id, w.token("restaurants", 0), "ACCEPTED").status());
    }

    @Test
    void failedAttemptCannotAcceptOrderAndRetryGetsANewReference() throws Exception {
        World w = world(17, 0, 1);
        String id = createOrder(w, UUID.randomUUID().toString()).body().get("id").asText();
        String firstReference = "mock_failed_" + UUID.randomUUID();
        jdbc.update("insert into payments(id, order_id, provider_payment_id, amount, status, created_at) "
                        + "values (?::uuid, ?::uuid, ?, 499.00, 'PENDING', now() - interval '1 minute')",
                UUID.randomUUID().toString(), id, firstReference);
        assertEquals("processed", pay(id, firstReference, "499.00", "evt_fail_" + id,
                "payment.failed", "whsec_aiopen_r2_test").body().get("status").asText());
        assertEquals(409, status(id, w.token("restaurants", 0), "ACCEPTED").status());

        assertEquals(200, post("/api/orders/" + id + "/payments", w.token("customers", 0), "").status());
        JsonNode overview = get("/api/orders/" + id + "/payments", w.token("customers", 0)).body();
        assertEquals(2, overview.get("attempts").size());
        assertNotEquals(firstReference, overview.get("attempts").get(0).get("payment_reference").asText());
        assertEquals("SUCCEEDED", overview.get("attempts").get(0).get("status").asText());
        assertEquals("FAILED", overview.get("attempts").get(1).get("status").asText());
        assertEquals(200, status(id, w.token("restaurants", 0), "ACCEPTED").status());
    }

    @Test
    void nearestOnlineRiderThenTimeoutThenLateAccept() throws Exception {
        World w = world(12, 3, 1);
        ping(w, 0, 0.001);
        ping(w, 1, 0.010);
        ping(w, 2, 0.000);
        redis.opsForValue().set("rider:last_seen:" + w.id("riders", 2), "0");
        String order = readyOrder(w);

        JsonNode first = awaitOffer(w, 0);
        assertEquals(order, first.get("order_id").asText());
        jdbc.update("update rider_offers set expires_at = now() - interval '1 second' where id = ?::uuid",
                first.get("offer_id").asText());
        assertEquals(409, accept(w, 0, first.get("offer_id").asText()).status());

        awaitOffer(w, 1);
        assertEquals(0, load(w, 0));
        assertEquals(0, load(w, 2));
        assertEquals(0, jdbc.queryForObject("select count(*) from rider_assignments where order_id = ?::uuid",
                Integer.class, order));
    }

    @Test
    void acceptTrackDeliverAndAskSupport() throws Exception {
        World w = world(13, 1, 1);
        ping(w, 0, 0.001);
        String order = readyOrder(w);
        JsonNode offer = awaitOffer(w, 0);
        assertEquals(200, accept(w, 0, offer.get("offer_id").asText()).status());

        HttpResponse<java.io.InputStream> stream = http.send(
                request("/api/orders/" + order + "/track", w.token("customers", 0)).GET().build(),
                HttpResponse.BodyHandlers.ofInputStream());
        assertEquals(200, stream.statusCode());
        try (var reader = new BufferedReader(new InputStreamReader(stream.body(), StandardCharsets.UTF_8))) {
            assertEquals("event:snapshot", reader.readLine());
            assertEquals(200, status(order, w.token("riders", 0), "PICKED_UP").status());
            ExecutorService pool = Executors.newSingleThreadExecutor();
            try {
                assertTrue(pool.submit(() -> {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.equals("event:status")) return true;
                    }
                    return false;
                }).get(10, TimeUnit.SECONDS));
            } finally {
                pool.shutdownNow();
            }
            Res answer = post("/api/support/ask", w.token("customers", 0),
                    "{\"order_id\":\"" + order + "\",\"question\":\"Where is my order?\"}");
            assertTrue(answer.body().get("answer").asText().contains("picked up"));
            assertEquals(200, status(order, w.token("riders", 0), "DELIVERED").status());
        }
        assertEquals(0, load(w, 0));
    }

    @Test
    void competingOffersProduceOneAssignment() throws Exception {
        World w = world(14, 2, 1);
        String order = createOrder(w, "k1").body().get("id").asText();
        // READY without an outbox row, so only the two hand-made offers exist.
        jdbc.update("update orders set status = 'READY', next_dispatch_at = null where id = ?::uuid", order);
        String a = manualOffer(order, w.id("riders", 0));
        String b = manualOffer(order, w.id("riders", 1));

        List<Integer> codes = parallel(() -> accept(w, 0, a).status(), () -> accept(w, 1, b).status());

        assertEquals(List.of(200, 409), codes);
        assertEquals(1, jdbc.queryForObject("select count(*) from rider_assignments where order_id = ?::uuid",
                Integer.class, order));
        assertEquals(1, load(w, 0) + load(w, 1));
    }

    @Test
    void dispatchNeverExceedsCapacity() throws Exception {
        World w = world(15, 1, 2);
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            String order = createOrder(w, "k" + i).body().get("id").asText();
            jdbc.update("update orders set status = 'READY' where id = ?::uuid", order);
            ids.add(UUID.fromString(order));
        }
        ping(w, 0, 0.001);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            pool.invokeAll(ids.stream().map(id -> Executors.callable(() -> dispatch.dispatch(id))).toList());
        } finally {
            pool.shutdown();
        }
        // SKIP LOCKED may skip a busy row, so top up sequentially before asserting.
        ids.forEach(dispatch::dispatch);
        assertEquals(2, load(w, 0));
    }

    private String manualOffer(String orderId, String riderId) {
        UUID id = UUID.randomUUID();
        jdbc.update("update riders set active_load = active_load + 1 where id = ?::uuid", riderId);
        jdbc.update("insert into rider_offers(id, order_id, rider_id, status, expires_at, created_at) "
                + "values (?, ?::uuid, ?::uuid, 'PENDING', now() + interval '30 seconds', now())", id, orderId, riderId);
        return id.toString();
    }

    private List<Integer> parallel(Callable<Integer> a, Callable<Integer> b) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Integer> out = new ArrayList<>();
            for (var f : pool.invokeAll(List.of(a, b))) out.add(f.get());
            Collections.sort(out);
            return out;
        } finally {
            pool.shutdown();
        }
    }
}
