# Blinkut Flash Sale

A flash-sale inventory and checkout backend built to never oversell. Built with AI assistance.

| | |
|---|---|
| Live | https://blinkut-nova.eastasia.cloudapp.azure.com/ |
| Dashboard | http://20.2.88.3/grafana/d/red |
| AI ops copilot | http://20.2.88.3/ops/ |

See [ARCHITECTURE.md](ARCHITECTURE.md) for the design, [docs/openapi.yaml](docs/openapi.yaml) for the API and [docs/events.md](docs/events.md) for event schemas.

## Stack
Java 21, Spring Boot 3.5, PostgreSQL 16, Redis 7, Redpanda (Kafka API), nginx, Prometheus, Grafana, Docker Compose, and a small Python copilot.

## Features
- Atomic stock reservations with a 120 s TTL
- Checkout saga with idempotency keys, signed payment webhooks, timeouts and compensation
- Transactional outbox, idempotent consumers, per-product ordering, replay
- CQRS catalog with a Redis cache that stays up when inventory is down
- Per-user rate limit, per-product waiting room, load shedding with `429` and `Retry-After`
- Correlated JSON logs, RED metrics, dashboard, AI ops copilot
- Dead-letter queue with a replay endpoint
- Bonus: nearest-store fulfilment and restock suggestions

## Repository layout
| Path | Contents |
|---|---|
| `inventory-service/` | Stock, reservations, expiry, outbox relay, eval hook |
| `checkout-service/` | Orders, saga worker, payment webhook, mock provider |
| `catalog-service/` | Read model, cache, replay, dead letters |
| `notification-service/` | Mock notifications from events |
| `copilot/` | AI ops copilot |
| `deploy/` | nginx, Prometheus and Grafana configuration |
| `loadtest/` | k6 spike test and chaos test |

## Run it
Needs Docker with Compose, and about 8 GB RAM.

    cp .env.example .env   # edit the secrets
    docker compose up -d --build
    curl localhost/actuator/health

| Variable | Purpose | Default |
|---|---|---|
| `POSTGRES_PASSWORD` | Database password | required |
| `JWT_SECRET` | Signs user tokens, 32+ characters | required |
| `INTERNAL_TOKEN` | Operator and service calls, 16+ characters; also the Grafana admin password | required |
| `EVAL_ENABLED` | Enables `/api/eval/setup` | `false` |
| `PAYMENT_WEBHOOK_SECRET` | HMAC secret | `whsec_aiopen_r2_test` |
| `PAYMENT_FAILURE_RATE` | Share of mock payments that fail | `0.1` |
| `WAITING_ROOM_SLOTS` | Waiting room size per product | `200` |
| `LLM_API_KEY`, `LLM_URL`, `LLM_MODEL` | Any OpenAI-compatible API; without a key the copilot uses rules | optional |

## Walkthrough
Requires `python3` to read the JSON.

    J='Content-Type: application/json'
    TOKEN=$(curl -s -X POST localhost/api/eval/setup -H "$J" \
      -d '{"store_id":"s1","product_id":"p1","stock":100,"users":1}' \
      | python3 -c 'import sys,json;print(json.load(sys.stdin)["users"][0]["token"])')

    curl -X POST localhost/api/cart/reserve -H "Authorization: Bearer $TOKEN" -H "$J" \
      -d '{"store_id":"s1","product_id":"p1","qty":1}'
    # -> {"reservation_id":"...","store_id":"s1","expires_at":"..."}

    curl -X POST localhost/api/checkout -H "Authorization: Bearer $TOKEN" -H "$J" \
      -H 'Idempotency-Key: k1' -d '{"reservation_id":"<id from above>"}'
    # -> {"id":"...","status":"PENDING_PAYMENT", ...}

    curl localhost/api/orders/<order id> -H "Authorization: Bearer $TOKEN"
    curl localhost/api/stores/s1/products

## API
| Method and path | Auth | Notes |
|---|---|---|
| `GET /api/stores/{storeId}/products` | none | Cached read model |
| `POST /api/cart/reserve` | Bearer | `409` sold out, `429` busy |
| `POST /api/checkout` | Bearer | Needs `Idempotency-Key` |
| `GET /api/orders/{id}` | Bearer | Owner only |
| `POST /api/payments/webhook` | HMAC | `X-Signature` |
| `POST /api/eval/setup` | env flag | Test hook |
| `GET /api/stores/{storeId}/restock-suggestions` | none | Bonus |
| `GET /ops/ask?q=...&at=HH:MM` | none | Time is IST |

Webhook body: `{"event_id":"...","order_id":"...","status":"SUCCEEDED|FAILED"}`

## Bonus features
**Nearest store.** Add `"allow_nearby": true` to a reserve request. If the store is sold out, up to three nearby stores with stock are tried, closest first. Demo stores with locations are `s1`, `s2`, `s3`. Seed `s1` with 0 and `s2` with 5, reserve from `s1`, and the response shows `"store_id":"s2"`.

**Restock suggestions.** From confirmed sales in the last hour: `suggested = sales per hour x 4 hours of cover - available`, never below zero.

## Operations
    curl -X POST localhost/internal/catalog/replay -H "X-Internal-Token: $INTERNAL_TOKEN"
    curl -X POST localhost/internal/catalog/dead-letters/replay -H "X-Internal-Token: $INTERNAL_TOKEN"
    docker compose logs -f inventory checkout

## Tests
    mvn verify     # needs Java 21 and Docker

CI runs this on every push. It covers 300 concurrent reservations against 50 units, releasing twice, duplicate checkout and webhook, compensation, late payment, signature checks and out-of-order events.

## Load test
    sudo docker run --rm -i --network host -e BASE_URL=http://localhost grafana/k6:0.54.0 run - < loadtest/flash.js

One product, 500 units, target 500 requests/s for 60 s, run on the same 2 vCPU, 8 GB VM as the application.

| Metric | Result |
|---|---|
| Requests/s | 484.5 |
| p95 latency | 821 ms |
| Error rate (`409` and `429` are expected responses) | 0.00% |
| Dropped iterations | 896 |
| Units reserved | 500 of 500 |
| Oversell | 0 |

This does not show that the system handles 3,000 requests/s.

## Chaos test
    bash loadtest/chaos.sh

Kills the catalog consumer, changes stock, restarts it and waits for the read model to catch up. Recovery can take about 45 s while Kafka detects the dead consumer.
