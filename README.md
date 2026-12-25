#Delivery— Order Dispatch & Realtime Tracking Backend

A production-minded **Java 21 + Spring Boot** backend for **Tomato Live**, a single-city food delivery platform engineered to handle **50,000 orders/day**, high-frequency rider location pings, race-free asynchronous dispatch, and live customer tracking.

- **Live API Base URL:** https://deliveryproject-production-7ef2cb2d.up.railway.app
- **OpenAPI / Swagger UI:** https://deliveryproject-production-7ef2cb2d.up.railway.app/swagger-ui/index.html#
- **Health Check:** https://deliveryproject-production-7ef2cb2d.up.railway.app/actuator/health

---

## 1. System Architecture

Tomato Live uses a modular, decoupled architecture so that heavy dispatch logic never blocks HTTP request threads and high-frequency location writes never bottleneck the relational database.

```text
                         ┌──────────────────────────────────────────┐
                         │           Client Applications            │
                         │  (Customer / Restaurant / Rider / Admin) │
                         └────────────────────┬─────────────────────┘
                                              │ REST + JWT + SSE
                                              ▼
┌─────────────────────────────────────────────────────────────────────────────────────┐
│                      Spring Boot 3.4 API (Java 21 Virtual Threads)                  │
│  ┌────────────────┐  ┌──────────────────┐  ┌──────────────────┐  ┌───────────────┐  │
│  │   Order API    │  │  Rider Ingestion │  │ Tracking Gateway │  │  AI Support   │  │
│  │ (State Machine │  │  (5s GPS Pings)  │  │  (SSE Streaming) │  │ (Tool-Backed) │  │
│  │ + Idempotency) │  └────────┬─────────┘  └────────▲─────────┘  └───────┬───────┘  │
│  └───────┬────────┘           │                     │                    │          │
│          │ Enqueue READY      │ GEOADD + 60s TTL    │ Push status/GPS    │          │
│          ▼                    ▼                     │                    │          │
│  ┌────────────────────────────────────┐             │                    │          │
│  │         Redis 7 (In-Memory)        │             │                    │          │
│  │  • Streams: dispatch:orders        │             │                    │          │
│  │  • GEO:     riders:geo             │             │                    │          │
│  │  • TTL:     rider:online:<id> (60s)│             │                    │          │
│  └───────┬────────────────────────────┘             │                    │          │
│          │ Async Poll (never in HTTP)               │                    │          │
│          ▼                                          │                    │          │
│  ┌────────────────────────────────────┐             │                    │          │
│  │    Background Dispatch Worker &    ├─────────────┘                    │          │
│  │     30s Offer Expiry Scheduler     │                                  │          │
│  └───────┬────────────────────────────┘                                  │          │
└──────────┼───────────────────────────────────────────────────────────────┼──────────┘
           │ SELECT ... FOR UPDATE (Pessimistic Row Locks)                 │
           ▼                                                               ▼
┌─────────────────────────────────────────────────────────────────────────────────────┐
│                           PostgreSQL 16 (Flyway)                                    │
│     actors  |  orders  |  dispatch_offers  |  idempotency_keys  |  webhook_events   │
└─────────────────────────────────────────────────────────────────────────────────────┘
```

### Module Breakdown
| Package | Responsibility |
| :--- | :--- |
| `com.tomatolive.order` | Order CRUD, `Idempotency-Key` deduplication, strict state machine enforcement, and enqueuing `READY` orders to Redis Streams. |
| `com.tomatolive.dispatch` | Queue-driven `DispatchWorker` (consumes `dispatch:orders`), nearest-rider matching, 30s offer expiry scheduler, and lock-safe offer acceptance. |
| `com.tomatolive.rider` | 5-second location ping ingestion into Redis GEO, 60-second online heartbeat TTL, and rider offer endpoints. |
| `com.tomatolive.tracking` | Realtime **Server-Sent Events (SSE)** gateway with live Haversine ETA calculation. |
| `com.tomatolive.payment` | Raw-body HMAC-SHA256 webhook signature verification and idempotent payment confirmation. |
| `com.tomatolive.support` | Grounded support Q&A (`POST /api/support/ask`) backed by live order/rider queries and operational delay classification. |
| `com.tomatolive.config` | Stateless JWT authentication, role-based access control (RBAC), per-IP rate limiting, and OpenAPI configuration. |
| `com.tomatolive.eval` | Environment-gated evaluation hook (`POST /api/eval/actors`) for automated testing and load simulation. |

---

## 2. Key Engineering Decisions

### Preventing Double Assignment & Capacity Overflow
In `DispatchService.acceptOffer()`, all assignments execute inside a single `@Transactional` boundary using **PostgreSQL pessimistic row locks (`SELECT ... FOR UPDATE`)**:
1. Locks the `dispatch_offers` row and verifies `status == PENDING` and `expires_at > now`.
2. Locks the `orders` row and verifies `rider_id IS NULL`.
3. Locks the `actors` (rider) row and verifies `active_orders < capacity`.
4. Assigns `order.rider_id`, increments `rider.active_orders`, marks the offer `ACCEPTED`, and expires all other pending offers for that order.

Under concurrent acceptance races, parallel transactions serialize on the row locks—guaranteeing **zero double assignments** and returning `409 ALREADY_ASSIGNED` or `409 CAPACITY_EXCEEDED` to losing requests.

### Handling Late Acceptance After the 30-Second Timeout
Each offer is created with `expires_at = now + 30s`.
- Even if a rider submits `POST /api/riders/{id}/offers/{offerId}/accept` before the background expiry scheduler (`DispatchWorker.expireStaleOffers()`, running every 5 seconds) sweeps the table, `acceptOffer()` checks `offer.getExpiresAt().isBefore(Instant.now())` and immediately rejects the request with `409 OFFER_EXPIRED`.
- When an offer expires, the scheduler marks it `EXPIRED` and re-enqueues the `order_id` onto Redis Streams so the worker offers it to the **next nearest eligible rider** (skipping riders already tried).

### Scaling 5-Second Rider Location Writes
At 50,000 orders/day with hundreds of active riders pinging every 5 seconds, writing GPS coordinates to a relational database creates heavy write contention. Instead:
- `POST /api/riders/{id}/location` bypasses PostgreSQL completely and writes directly to **Redis in-memory**:
  - `GEOADD riders:geo <lng> <lat> <riderId>` for $O(\log N)$ radius queries.
  - `SET rider:online:<riderId> "1" EX 60` for automatic offline detection.
- If a rider stops pinging for **60 seconds**, Redis automatically evicts their online key with zero background cleanup queries.

---

## 3. Order State Machine & Cancellation Rules

```text
PLACED ──(payment.succeeded)──▶ ACCEPTED ──▶ READY ──(rider pickup)──▶ PICKED_UP ──▶ DELIVERED
   │                                │          │
   └──────────────┬─────────────────┴──────────┘
                  ▼
              CANCELLED
```

- **Payment Gate:** Transitioning `PLACED → ACCEPTED` is strictly rejected (`402 PAYMENT_REQUIRED`) until a verified `payment.succeeded` webhook has updated `payment_status = SUCCEEDED`.
- **Cancellation Rules:**
  - Allowed from `PLACED`, `ACCEPTED`, or `READY`.
  - **Blocked** once an order reaches `PICKED_UP`, `DELIVERED`, or `CANCELLED` (`409 INVALID_TRANSITION`).
  - When an order transitions to `DELIVERED` or `CANCELLED`, any assigned rider's `active_orders` count is atomically decremented under a row lock to free their capacity.
- **Idempotent Order Creation:** `POST /api/orders` checks the `Idempotency-Key` header against the `idempotency_keys` table. Retrying with the same key returns the original response without creating a duplicate order.

---

## 4. Realtime Tracking Protocol (SSE)

Tomato Live uses **Server-Sent Events (SSE)** over HTTP at `GET /api/orders/{id}/track` (`Content-Type: text/event-stream`), backed by **Java 21 Virtual Threads** so thousands of long-lived tracking connections consume minimal memory.

**Why SSE over WebSockets?** Order tracking is strictly server-to-client push. SSE works natively over standard HTTP/HTTPS, auto-reconnects in browsers, and passes cleanly through cloud load balancers without sticky-session upgrade complexity.

### Event Types
1. **`order_status`** — Emitted immediately upon subscribing and on every status or rider assignment change:
   ```json
   {
     "order_id": "ord_a1b2c3d4e5f6",
     "status": "PICKED_UP",
     "rider_id": "rid_9f8e7d6c5b",
     "eta_minutes": 10
   }
   ```
2. **`rider_location`** — Emitted on every 5-second GPS ping from the assigned rider while the order is `READY` or `PICKED_UP`, with dynamically recalculated Haversine ETA (~25 km/h urban speed):
   ```json
   {
     "order_id": "ord_a1b2c3d4e5f6",
     "status": "PICKED_UP",
     "rider_location": { "lat": 28.6175, "lng": 77.2120 },
     "eta_minutes": 6
   }
   ```

---

## 5. Authentication, Roles & Consistent Error Format

- **Auth:** Stateless JWT (`Authorization: Bearer <token>`).
- **Roles:** `CUSTOMER`, `RESTAURANT`, `RIDER`, `ADMIN` (enforced via Spring Security `@PreAuthorize`).
- **Rate Limiting (Bonus):** Per-IP token-bucket filter (`200 req/s`) returning `429 RATE_LIMITED`.
- **Consistent Error Response:** All validation, auth, state machine, and conflict errors return a single JSON schema:
  ```json
  {
    "code": "INVALID_TRANSITION",
    "message": "Cannot transition order from PLACED to DELIVERED",
    "status": 409,
    "timestamp": "2026-01-15T10:30:00Z",
    "details": {}
  }
  ```

---

## 6. Environment Variables

| Variable | Default | Description |
| :--- | :--- | :--- |
| `PORT` | `8080` | HTTP server port |
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/tomatolive` | PostgreSQL JDBC connection string |
| `DB_USER` | `tomato` | PostgreSQL username |
| `DB_PASSWORD` | `tomato_pass` | PostgreSQL password |
| `REDIS_HOST` | `localhost` | Redis host |
| `REDIS_PORT` | `6379` | Redis port |
| `SPRING_DATA_REDIS_PASSWORD` | *(none)* | Redis password, required on Railway |
| `JWT_SECRET` | *(32+ char string)* | HMAC-SHA256 signing secret for JWTs |
| `WEBHOOK_SECRET` | `whsec_aiopen_r2_test` | Payment webhook HMAC-SHA256 secret |
| `EVAL_ENABLED` | `true` | Enables/disables `POST /api/eval/actors` |
| `DISPATCH_RADIUS_KM` | `5.0` | Search radius (km) for nearby riders |

---

## 7. Setup & Deployment

### Local Development (Docker Compose)
Runs PostgreSQL 16, Redis 7, and the Spring Boot API together:
```bash
docker compose up --build
```
- API Base URL: `http://localhost:8080`
- Swagger UI: `http://localhost:8080/docs`

### Running Tests & Concurrency Simulator
```bash
# Run unit tests (State Machine + Payment Webhook HMAC)
mvn test

# Run the 100-rider / 300-order concurrency simulator (with server running)
python3 scripts/simulate.py
```

### Cloud Deployment (Railway / Docker)
1. Push this repository to GitHub.
2. Create a new project on **Railway** from the GitHub repository (auto-detects `Dockerfile`).
3. Add **PostgreSQL** and **Redis** services to the same Railway project.
4. Configure the environment variables from Section 6 (`DATABASE_URL`, `DB_USER`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`, `SPRING_DATA_REDIS_PASSWORD`, `WEBHOOK_SECRET=whsec_aiopen_r2_test`, `EVAL_ENABLED=true`, `JWT_SECRET`).
   - `DATABASE_URL` must be a JDBC URL: `jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}`.
   - On a 1 GB instance, also set `JAVA_TOOL_OPTIONS=-Xmx384m` to avoid running out of memory.
5. Generate a public domain on port `8080` and verify `/actuator/health` and `/docs`.

---

## 8. API Usage Examples

### 1. Seed Test Actors (Eval Hook)
```bash
curl -X POST http://localhost:8080/api/eval/actors \
  -H "Content-Type: application/json" \
  -d '{
    "riders": 2,
    "restaurants": 1,
    "customers": 1,
    "near": {"lat": 28.6139, "lng": 77.2090},
    "rider_capacity": 2
  }'
```

### 2. Create Order (Idempotent)
```bash
curl -X POST http://localhost:8080/api/orders \
  -H "Authorization: Bearer <CUSTOMER_TOKEN>" \
  -H "Idempotency-Key: order-key-001" \
  -H "Content-Type: application/json" \
  -d '{
    "restaurant_id": "<RESTAURANT_ID>",
    "total": 450.00,
    "delivery_lat": 28.6200,
    "delivery_lng": 77.2150
  }'
```

### 3. Confirm Payment via Signed Webhook
`X-Signature` format: `t=<unix_seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw_body>")>`
```bash
curl -X POST http://localhost:8080/api/payments/webhook \
  -H "Content-Type: application/json" \
  -H "X-Signature: t=1700000000,v1=<COMPUTED_HEX_SIGNATURE>" \
  -d '{"id":"evt_001","type":"payment.succeeded","data":{"order_id":"<ORDER_ID>","amount":450.00}}'
```

### 4. Advance Order Status (`ACCEPTED` → `READY` → `PICKED_UP` → `DELIVERED`)
```bash
curl -X POST http://localhost:8080/api/orders/<ORDER_ID>/status \
  -H "Authorization: Bearer <RESTAURANT_TOKEN>" \
  -H "Content-Type: application/json" \
  -d '{"status": "READY"}'
```

### 5. Rider Location Ping, Poll Offers & Accept
```bash
# Send 5-second GPS ping
curl -X POST http://localhost:8080/api/riders/<RIDER_ID>/location \
  -H "Authorization: Bearer <RIDER_TOKEN>" \
  -H "Content-Type: application/json" \
  -d '{"lat": 28.6145, "lng": 77.2095}'

# Check pending dispatch offers
curl http://localhost:8080/api/riders/<RIDER_ID>/offers \
  -H "Authorization: Bearer <RIDER_TOKEN>"

# Accept offer (race-safe)
curl -X POST http://localhost:8080/api/riders/<RIDER_ID>/offers/<OFFER_ID>/accept \
  -H "Authorization: Bearer <RIDER_TOKEN>"
```

### 6. Live Tracking (SSE) & Grounded AI Support
```bash
# Stream live order status, rider location, and ETA
curl -N http://localhost:8080/api/orders/<ORDER_ID>/track \
  -H "Authorization: Bearer <CUSTOMER_TOKEN>"

# Ask support ("where is my order?" / "why is it late?")
curl -X POST http://localhost:8080/api/support/ask \
  -H "Authorization: Bearer <CUSTOMER_TOKEN>" \
  -H "Content-Type: application/json" \
  -d '{"order_id": "<ORDER_ID>", "question": "Where is my order and why is it late?"}'
```
