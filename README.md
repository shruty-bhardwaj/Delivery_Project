# Tomato Live: Order Dispatch & Tracking Backend

Production-minded Spring Boot (Java 21) backend for Tomato Live, a single-city food delivery service designed for 50,000 orders/day.

## Architecture
- **Order API (`com.tomatolive.order`)**: REST API with JWT RBAC (`CUSTOMER`, `RESTAURANT`, `RIDER`, `ADMIN`), `Idempotency-Key` support on `POST /api/orders`, and strict state machine (`PLACED -> ACCEPTED -> READY -> PICKED_UP -> DELIVERED`, plus `CANCELLED`).
- **Async Dispatch Worker (`com.tomatolive.dispatch`)**: Decoupled from HTTP requests via **Redis Streams** (`dispatch:orders`). On `READY`, enqueues the order; the background worker queries Redis GEO for the nearest online rider within `DISPATCH_RADIUS_KM` and creates a 30-second expiring offer. Expired offers are automatically re-enqueued to the next eligible rider.
- **Concurrency Safety**: Offer acceptance (`POST /api/riders/:id/offers/:offerId/accept`) uses PostgreSQL pessimistic row locking (`SELECT ... FOR UPDATE`) to guarantee zero duplicate assignments and strict rider capacity enforcement.
- **Rider Location Ingestion (`com.tomatolive.rider`)**: Stores 5-second location pings in **Redis GEO** (`riders:geo`) with a 60-second TTL heartbeat key (`rider:online:<id>`).
- **Realtime Tracking (`com.tomatolive.tracking`)**: **Server-Sent Events (SSE)** at `GET /api/orders/:id/track` powered by Java 21 Virtual Threads. Emits `order_status` and `rider_location` events with live Haversine-based ETA updates.
- **Payment Webhook (`com.tomatolive.payment`)**: Verifies `X-Signature: t=<ts>,v1=<hmac_sha256>` against the raw request body using `WEBHOOK_SECRET` (`whsec_aiopen_r2_test`) and processes events idempotently.
- **AI Support (`com.tomatolive.support`)**: `POST /api/support/ask` queries live order and rider location data (never invents status) and classifies operational delay reasons.

## Quick Start (Local)
```bash
docker compose up --build
```
- API: `http://localhost:8080`
- OpenAPI / Swagger UI: `http://localhost:8080/docs`

## Environment Variables
| Variable | Default | Description |
| :--- | :--- | :--- |
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/tomatolive` | PostgreSQL JDBC URL |
| `DB_USER` / `DB_PASSWORD` | `tomato` / `tomato_pass` | Database credentials |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` | Redis connection |
| `JWT_SECRET` | *(32+ char string)* | HMAC secret for JWT signing |
| `WEBHOOK_SECRET` | `whsec_aiopen_r2_test` | Payment webhook HMAC-SHA256 secret |
| `EVAL_ENABLED` | `true` | Gates `POST /api/eval/actors` |
| `DISPATCH_RADIUS_KM` | `5.0` | Search radius for rider dispatch |

## API Usage Example
1. **Create test actors**:
   ```bash
   curl -X POST http://localhost:8080/api/eval/actors      -H "Content-Type: application/json"      -d '{"riders": 2, "restaurants": 1, "customers": 1, "near": {"lat": 28.6139, "lng": 77.2090}, "rider_capacity": 2}'
   ```
2. **Create order (idempotent)**:
   ```bash
   curl -X POST http://localhost:8080/api/orders      -H "Authorization: Bearer <CUSTOMER_TOKEN>"      -H "Idempotency-Key: req-001"      -H "Content-Type: application/json"      -d '{"restaurant_id": "<RESTAURANT_ID>", "total": 450.00, "delivery_lat": 28.6200, "delivery_lng": 77.2150}'
   ```
