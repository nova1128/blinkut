CREATE TABLE orders (
  id              UUID PRIMARY KEY,
  user_id         TEXT NOT NULL,
  idempotency_key TEXT NOT NULL,
  reservation_id  UUID NOT NULL UNIQUE,
  status          TEXT NOT NULL CHECK (status IN
      ('PENDING_PAYMENT','PAID','CANCELLING','REFUND_PENDING','CONFIRMED','CANCELLED','REFUNDED')),
  correlation_id  TEXT NOT NULL,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (user_id, idempotency_key)
);
CREATE INDEX orders_open ON orders (created_at)
  WHERE status IN ('PENDING_PAYMENT','PAID','CANCELLING','REFUND_PENDING');
CREATE TABLE payment_event (event_id TEXT PRIMARY KEY, order_id UUID NOT NULL);
