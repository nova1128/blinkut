# Architecture

Services: gateway, catalog, inventory, checkout, notification (only inventory exists so far).

- PostgreSQL is the source of truth for stock.
- Redis: rate limits, waiting room, cache.
- Redpanda: events, published through an outbox.
