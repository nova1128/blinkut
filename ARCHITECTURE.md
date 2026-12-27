# Architecture

## Goals
1. Never sell more units than exist.
2. Never charge or confirm twice.
3. Degrade by rejecting requests, not by corrupting data.

```mermaid
flowchart LR
  C[Client] --> N[nginx]
  N --> I[inventory]
  N --> O[checkout]
  N --> R[catalog]
  N --> A[copilot]
  I --> P[(PostgreSQL)]
  I --> Q[(Redis)]
  I -- outbox relay --> K[Redpanda]
  O -- HTTP --> I
  O --> P
  K --> R
  K --> W[notification]
  R --> P
  R --> Q
  W --> P
```

## Services
| Service | Owns | Responsibility |
|---|---|---|
| inventory | stock, reservations, outbox | Source of truth per store and product |
| checkout | orders, payment events | Saga across payment and inventory |
| catalog | product view, dead letters | Fast reads |
| notification | notifications | One mock notification per confirm or release |

Each service has its own schema in one PostgreSQL instance and does not read another's tables. Checkout asks inventory over HTTP with an internal token.

## Reservations and overselling
```sql
UPDATE stock SET available = available - ?, version = version + 1
WHERE store_id = ? AND product_id = ? AND available >= ?
RETURNING available, version
```
The check and the decrement are one statement. Concurrent updates of the same row wait for its lock and then re-check the condition, so two requests cannot both take the last unit. `CHECK (available >= 0)` is a backstop. The reservation and its outbox row are written in the same transaction.

Reservation states: `HELD -> CONFIRMED` or `HELD -> RELEASED`. Every transition requires `HELD`, so stock is returned at most once. A sweeper releases expired holds every second.

## Checkout saga
```mermaid
stateDiagram-v2
  [*] --> PENDING_PAYMENT
  PENDING_PAYMENT --> PAID: success webhook
  PENDING_PAYMENT --> CANCELLING: failure or 90 s timeout
  PAID --> CONFIRMED: hold confirmed
  PAID --> REFUNDED: hold already gone
  CANCELLING --> CANCELLED: hold released
  CANCELLING --> REFUND_PENDING: late success
  REFUND_PENDING --> REFUNDED: hold released
  CANCELLED --> REFUNDED: late success
```
The webhook only records the outcome. A worker runs every 500 ms, calls inventory and retries until it gets an answer, so a restart or an inventory outage loses nothing. Confirm and release are idempotent. Refunds are mocked as a state.

### Idempotency
| Risk | Protection |
|---|---|
| Client retries checkout | Unique `(user_id, idempotency_key)` returns the same order; a different reservation gets `422` |
| Two keys for one reservation | Unique `reservation_id` |
| Duplicate webhook | Unique `event_id` |
| Forged or replayed webhook | HMAC over timestamp and raw body, constant-time comparison, 300 s window |

## Events
The outbox avoids dual writes: the state change and the event commit together. A single relay publishes every 200 ms in outbox order, keyed by `store:product`, to a 6-partition topic with unlimited retention. Delivery is at-least-once.

- The catalog applies an event only if its `version` is newer, so duplicates and old events change nothing.
- Notification deduplicates on `event_id`.
- A catalog event that still fails after 3 retries goes to a dead-letter table and can be replayed. Notification has no dead-letter table.
- Replay clears the read model and re-reads the topic from the beginning.

## Consistency model
Stock is strongly consistent in PostgreSQL. The catalog is eventually consistent, normally within seconds, with a 5 s cache TTL bounding stale cache entries. A reservation always checks PostgreSQL, never the cache.

## Spike protection
| Layer | Behaviour |
|---|---|
| Rate limit | 10 reserve requests per second per user |
| Waiting room | Per product, first come, 200 slots; others get `429` and keep their place while retrying |
| Load shedding | 30 database connections; waiting more than 1 s returns `429` |
| Cache | Catalog reads do not call inventory |
| Redis failure | Admission fails open and the database still prevents overselling |

## Observability and AI ops
Services write JSON logs with a correlation ID, which checkout passes to inventory on confirm and release and which is stored in events. Prometheus scrapes rate, errors and duration. The copilot collects 5-minute metrics and the warnings, errors and 5xx logs within 150 s of the requested time, then asks an LLM to explain using only that evidence. Without an LLM it falls back to a rule-based summary.

## Decisions
| Choice | Why | Cost |
|---|---|---|
| Redpanda | Kafka API, per-key ordering, replay, one small container | Single broker |
| JDBC, not JPA | Correctness depends on explicit conditional SQL | More hand-written code |
| Orchestrated saga | One place to see order state and retry | Checkout depends on inventory's API |
| One VM with Compose | Low cost and simple to reproduce | No redundancy |

## Hardest race
Payment succeeding while the reservation expires. Both paths need the `HELD` state, so one wins. If expiry wins, the order becomes `REFUNDED` rather than `CONFIRMED`.

## What breaks first at 10x
1. The hot product's stock row, which serialises its reservations. Options: split stock into buckets or gate admission with a Redis counter.
2. The single VM's CPU. Separate the database, broker and services, and add instances.
3. The single outbox relay. Partition it by key so ordering is kept.

## Known limits
- One VM, no replication or backups.
- TLS ends at Caddy; traffic inside the VM is plain HTTP.
- The eval hook is public while enabled.
- The dashboard and copilot are open to anyone, including log excerpts.
- Checkout publishes no events of its own.
- The catalog shows partial data during a replay.
- The mock payment timer is in memory; after a restart, pending orders time out and are cancelled.
- No Kubernetes manifests.
