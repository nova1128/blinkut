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
