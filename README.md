# Blinkut Flash Sale

Work in progress. Built with AI assistance.

## Run
    cp .env.example .env   # then edit the secrets
    docker compose up --build

## Try it
    curl -X POST localhost:8081/api/eval/setup -H 'Content-Type: application/json' \
      -d '{"store_id":"s1","product_id":"p1","stock":100,"users":2}'

## Done
- Database schema, eval setup hook, API and event contracts
- Reserve, confirm, release and TTL expiry, with a concurrency test
- Bonus: nearest-store fulfilment (`"allow_nearby": true`) and restock suggestions

## Reserve
    curl -X POST localhost:8081/api/cart/reserve -H "Authorization: Bearer $TOKEN" \
      -H 'Content-Type: application/json' -d '{"store_id":"s1","product_id":"p1","qty":1}'

## Restock suggestions
    curl localhost:8081/internal/stores/s1/restock-suggestions -H "X-Internal-Token: $INTERNAL_TOKEN"
