# Blinkut Flash Sale

Zero-oversell flash-sale backend. Built with AI assistance.

Live: http://20.2.88.3 ([dashboard](http://20.2.88.3/grafana/d/red), [ops copilot](http://20.2.88.3/ops/))

## Run
    cp .env.example .env   # then edit the secrets
    docker compose up --build

## Try it
    curl -X POST localhost/api/eval/setup -H 'Content-Type: application/json' \
      -d '{"store_id":"s1","product_id":"p1","stock":100,"users":2}'

## Bonus features
- **Nearest-store fulfilment:** send `"allow_nearby": true` to reserve. Demo stores with locations: `s1`, `s2`, `s3`.
  Seed `s1` with 0 and `s2` with 5 of a product, reserve from `s1`, and the response shows `"store_id": "s2"`.
- **Restock suggestions:** `GET /api/stores/s1/restock-suggestions`, from confirmed sales in the last hour.

## Reserve
    curl -X POST localhost/api/cart/reserve -H "Authorization: Bearer $TOKEN" \
      -H 'Content-Type: application/json' -d '{"store_id":"s1","product_id":"p1","qty":1}'

## Checkout
    curl -X POST localhost/api/checkout -H "Authorization: Bearer $TOKEN" -H 'Idempotency-Key: k1' \
      -H 'Content-Type: application/json' -d '{"reservation_id":"..."}'

Order states: PENDING_PAYMENT -> PAID -> CONFIRMED, or CANCELLING -> CANCELLED. Late payments go through REFUND_PENDING to REFUNDED (mock refund).
Webhook body: `{"event_id": "...", "order_id": "...", "status": "SUCCEEDED|FAILED"}`

## Catalog and events
    curl localhost/api/stores/s1/products
    curl -X POST localhost/internal/catalog/replay -H "X-Internal-Token: $INTERNAL_TOKEN"
    curl -X POST localhost/internal/catalog/dead-letters/replay -H "X-Internal-Token: $INTERNAL_TOKEN"

## Load test
    sudo docker run --rm -i --network host -e BASE_URL=http://localhost grafana/k6:0.54.0 run - < loadtest/flash.js

Results (k6 on the same 2 vCPU, 8 GB VM as the app; target 500 req/s for 60 s): 484.5 req/s, p95 821 ms, 0.00% errors, 896 dropped iterations, 500 of 500 units reserved, oversell 0.

## Chaos test
    bash loadtest/chaos.sh
