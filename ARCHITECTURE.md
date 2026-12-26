# Architecture

```mermaid
flowchart LR
  C[Client] --> N[nginx]
  N --> I[inventory] & O[checkout] & R[catalog]
  I --> P[(PostgreSQL)]
  I --> Q[(Redis)]
  I -- outbox relay --> K[Redpanda]
  O -- HTTP --> I
  O --> P
  K --> R & W[notification]
  R --> P & Q
```

Each service owns its own schema in one PostgreSQL instance.

## Consistency model
Stock is strongly consistent in PostgreSQL (one conditional UPDATE). The catalog is eventually consistent:
outbox, Kafka keyed by store:product, version-checked upsert, 5 s cache TTL. Delivery is at-least-once,
so every consumer is idempotent.

## Hardest race
Payment success against reservation expiry. Both transitions require status HELD, so one wins. If expiry
wins, the order becomes REFUNDED (mock refund).

## Why Redpanda
Kafka API, per-key ordering and replay from a retained log, as a single small container.

## Spike protection
Per-user rate limit and a per-product waiting room in Redis (429 with Retry-After), a 1 s database pool
timeout that sheds load, and a cached catalog that does not call inventory.

## What breaks first at 10x
The hot stock row serialises every reservation of one product. Next: the single host and single outbox
relay. Fixes: a Redis admission counter or stock split into buckets, separate databases, more hosts.

## Known limits
Single VM with no replication; HTTP without TLS; the public eval hook is for grading; checkout emits no
events of its own; catalog replay shows partial data while it runs.
