# Architecture

Services: gateway, catalog, inventory, checkout, notification (inventory and checkout exist so far).

- PostgreSQL is the source of truth for stock.
- Redis: rate limits, waiting room, cache.
- Redpanda: events, published through an outbox.

Checkout keeps its own schema and calls inventory over HTTP. The saga is a state machine in the orders table, retried until inventory answers. nginx is the single public entry point.
