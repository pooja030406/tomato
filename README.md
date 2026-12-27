# Tomato Live

Food-delivery dispatch backend: Java 21, Spring Boot 3.3, PostgreSQL, Redis GEO, Kafka, SSE, JWT.

## Verification status

- **Passed:** 21 non-container backend tests, including SPA security, Kafka truststore, order and payment tests.
- **Passed:** frontend production build (`npm run build`).
- **Blocked:** full `mvn test`; Testcontainers could not initialize because the Docker daemon is unavailable.
  The integration tests compile, but live HTTP/database behavior was not verified here.

## Architecture

```mermaid
flowchart LR
  C[Clients] --> A[Controllers + JWT]
  A --> S[Services]
  S --> P[(PostgreSQL)]
  S --> R[(Redis GEO)]
  P -- outbox --> K[Kafka]
  K --> D[Dispatch consumer] --> S
  S -- after commit --> E[SSE stream]
  S --> L[OpenRouter]
```

Packages: `controller`, `service`, `repository`, `entity`, `dto`, `security`, `config`, `exception`,
`dispatch` (queue and schedulers).

## Run

Prerequisite: Docker with Compose. Tests also need JDK 21 and Maven 3.9.

```bash
cp .env.example .env        # set JWT_SECRET
docker compose up --build
curl localhost:8080/actuator/health
mvn verify                  # unit + Testcontainers tests (needs Docker)
python3 scripts/simulate_load.py
```

Swagger UI: http://localhost:8080/docs

## Configuration

| Variable | Default | Meaning |
|---|---|---|
| `JWT_SECRET` | compose: local-only value | HMAC key, 32+ bytes |
| `JWT_EXPIRY_SECONDS` | 86400 | Token lifetime |
| `EVAL_ACTORS_ENABLED` | false (compose: true) | Evaluation hook. Disable in production |
| `SEED_DATA_ENABLED` | false (compose: true) | Demo accounts. Disable in production |
| `PAYMENT_WEBHOOK_SECRET` | empty (compose: `whsec_aiopen_r2_test`) | Server-side webhook HMAC secret; use a random secret outside local development |
| `PAYMENT_WEBHOOK_TOLERANCE_SECONDS` | 300 | Timestamp window |
| `MOCK_PAYMENT_OUTCOME` | `SUCCESS` | Mock checkout outcome: `SUCCESS` or `FAILURE` |
| `DISPATCH_RADIUS_KM` | 5 | Search radius |
| `DISPATCH_OFFER_TIMEOUT_SECONDS` | 30 | Offer lifetime |
| `DISPATCH_REOFFER_COOLDOWN_SECONDS` | 300 | Before the same rider is re-offered an order |
| `RIDER_OFFLINE_SECONDS` | 60 | Ping age limit |
| `ETA_SPEED_KMH` | 20 | ETA speed |
| `OPENROUTER_API_KEY`, `OPENROUTER_MODEL`, `OPENROUTER_BASE_URL` | empty | AI support; deterministic answers if unset |

Database and broker: `SPRING_DATASOURCE_URL/USERNAME/PASSWORD`, `SPRING_DATA_REDIS_HOST/PORT`,
`KAFKA_BOOTSTRAP_SERVERS`. Change any local default before deploying.

For a remote Kafka broker, configure the existing `spring.kafka.properties.security.protocol` as
`SSL` or `SASL_SSL` and provide Aiven's official CA certificate as a Render Secret File mounted at
`/etc/secrets/aiven-ca.pem`. The application creates a temporary PKCS12 truststore at startup and
uses it for Kafka producer, consumer, and admin clients without changing SASL credentials or
hostname verification. Startup fails closed if a remote broker is configured without TLS or the
CA file. Local Compose Kafka at `kafka:9092` remains PLAINTEXT and does not require the CA file.

## Seed accounts (password `Password123!`)

`admin@tomato.local`, `customer@tomato.local`, `restaurant@tomato.local` (two menu items),
`rider@tomato.local`.

## API

| Method and path | Who |
|---|---|
| `POST /api/auth/register`, `/api/auth/login` | public |
| `POST /api/eval/actors` | public when enabled |
| `GET /api/restaurants`, `/{id}`, `/{id}/menu` | any user |
| `PUT /api/restaurants/{id}`, `POST/PUT .../menu`, `GET .../orders` | owner, admin |
| `POST /api/orders` (`Idempotency-Key`), `GET /api/orders/my-orders` | customer |
| `GET /api/orders/{id}`, `/{id}/track` | participants, admin |
| `POST /api/orders/{id}/payments` | owning customer; creates/reuses an attempt and submits a signed mock webhook |
| `GET /api/orders/{id}/payments` | order participants, admin |
| `POST /api/orders/{id}/status` | per transition |
| `POST /api/riders/{id}/location`, `/offers/{offerId}/accept` or `/reject` | that rider |
| `GET /api/riders/{id}/offers` | that rider, admin |
| `POST /api/payments/webhook` | public endpoint; HMAC-SHA256 signature required |
| `POST /api/support/ask` | owning customer |

## Walkthrough (needs `jq` and `openssl`)

```bash
B=http://localhost:8080; J='Content-Type: application/json'
ACTORS=$(curl -s $B/api/eval/actors -H "$J" -d '{"riders":2,"restaurants":1,"customers":1,"near":{"lat":25.242,"lng":86.984},"rider_capacity":2}')
q(){ echo "$ACTORS" | jq -r "$1"; }
CT=$(q .customers[0].token); ST=$(q .restaurants[0].token); SID=$(q .restaurants[0].id)
RT=$(q .riders[0].token); RID=$(q .riders[0].id)
# Ping both riders (repeat within 60s to stay online)
for i in 0 1; do curl -s $B/api/riders/$(q .riders[$i].id)/location -H "$J" -H "Authorization: Bearer $(q .riders[$i].token)" -d '{"lat":25.242,"lng":86.984}'; done
OID=$(curl -s $B/api/orders -H "$J" -H "Authorization: Bearer $CT" -H 'Idempotency-Key: demo-1' \
  -d "{\"restaurant_id\":\"$SID\",\"items\":[{\"name\":\"Thali\",\"quantity\":1,\"unit_price\":499}]}" | jq -r .id)
curl -s -X POST $B/api/orders/$OID/payments -H "Authorization: Bearer $CT"
curl -s $B/api/orders/$OID/payments -H "Authorization: Bearer $CT"
for s in ACCEPTED READY; do curl -s $B/api/orders/$OID/status -H "$J" -H "Authorization: Bearer $ST" -d "{\"status\":\"$s\"}"; done
sleep 2
# The offer goes to the nearest rider; check both
for i in 0 1; do curl -s $B/api/riders/$(q .riders[$i].id)/offers -H "Authorization: Bearer $(q .riders[$i].token)"; echo; done
# Set RID/RT to the rider holding the offer, then:
OFFER=$(curl -s $B/api/riders/$RID/offers -H "Authorization: Bearer $RT" | jq -r '.offers[0].offer_id')
curl -s -X POST $B/api/riders/$RID/offers/$OFFER/accept -H "Authorization: Bearer $RT"
curl -N $B/api/orders/$OID/track -H "Authorization: Bearer $CT"
```

## Dispatch design

1. `READY` writes an `outbox_events` row in the same transaction. A publisher sends it to Kafka.
2. The consumer locks the order, searches Redis GEO nearest-first, and takes the first rider seen in
   the last 60s with free capacity (`FOR UPDATE SKIP LOCKED`).
3. One live offer per order. Creating it reserves capacity (`active_load + 1`).
4. A 1s sweeper expires offers stored in PostgreSQL, releases the reservation and requeues. It survives restarts.
5. Orders with no eligible rider are requeued about every 5s.
6. Accept locks order, then rider, then re-checks expiry, order state, rider freshness and load.
   `rider_assignments.order_id UNIQUE` and a load `CHECK` constraint back this up. Late accepts get 409.

## Rules

`PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED`. `ACCEPTED` needs a verified payment.
A customer may cancel while `PLACED`; restaurant or admin may cancel before pickup. Cancelling frees
reservations. Refunds are not implemented.

## Known limitations

- Not yet built or run (see above).
- Items sent with `unit_price` are trusted as the price; use `menu_item_id` for server pricing.
- SSE subscribers are held in memory, so run one app instance. Rider pings are not throttled.
- Offers are sent sequentially; no batching, surge or push notifications (riders poll).
- ETA is a straight-line estimate, not traffic aware.
- No rate limiting, token revocation or dead-letter topic.
- Latitudes beyond ±85.05 cannot be indexed by Redis GEO.
- The AI output check is keyword-based and falls back to a deterministic answer when in doubt.
