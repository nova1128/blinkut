# Blinkut Flash Sale

Work in progress. Built with AI assistance.

## Run
    cp .env.example .env   # then edit the secrets
    docker compose up --build

## Try it
    curl -X POST localhost/api/eval/setup -H 'Content-Type: application/json' \
      -d '{"store_id":"s1","product_id":"p1","stock":100,"users":2}'

## Done
- Database schema, eval setup hook, API and event contracts
- Reserve, confirm, release and TTL expiry, with a concurrency test
- Bonus: nearest-store fulfilment (`"allow_nearby": true`) and restock suggestions

## Reserve
    curl -X POST localhost/api/cart/reserve -H "Authorization: Bearer $TOKEN" \
      -H 'Content-Type: application/json' -d '{"store_id":"s1","product_id":"p1","qty":1}'

## Restock suggestions
    curl localhost/internal/stores/s1/restock-suggestions -H "X-Internal-Token: $INTERNAL_TOKEN"

## Checkout
    curl -X POST localhost/api/checkout -H "Authorization: Bearer $TOKEN" -H 'Idempotency-Key: k1' \
      -H 'Content-Type: application/json' -d '{"reservation_id":"..."}'

Order states: PENDING_PAYMENT -> PAID -> CONFIRMED, or CANCELLING -> CANCELLED. Late payments go through REFUND_PENDING to REFUNDED (mock refund).
Webhook body: `{"event_id": "...", "order_id": "...", "status": "SUCCEEDED|FAILED"}`

## Catalog and events
    curl localhost/api/stores/s1/products
    curl -X POST localhost/internal/catalog/replay -H "X-Internal-Token: $INTERNAL_TOKEN"
    curl -X POST localhost/internal/catalog/dead-letters/replay -H "X-Internal-Token: $INTERNAL_TOKEN"
