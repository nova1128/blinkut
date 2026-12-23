CREATE TABLE stock (
  store_id   TEXT   NOT NULL,
  product_id TEXT   NOT NULL,
  available  INT    NOT NULL CHECK (available >= 0),
  version    BIGINT NOT NULL DEFAULT 1,
  PRIMARY KEY (store_id, product_id)
);
CREATE TABLE reservation (
  id         UUID PRIMARY KEY,
  user_id    TEXT NOT NULL,
  store_id   TEXT NOT NULL,
  product_id TEXT NOT NULL,
  qty        INT  NOT NULL CHECK (qty > 0),
  status     TEXT NOT NULL CHECK (status IN ('HELD','CONFIRMED','RELEASED')),
  expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX reservation_expiry ON reservation (expires_at) WHERE status = 'HELD';
CREATE TABLE outbox (
  id           BIGSERIAL PRIMARY KEY,
  event_id     UUID NOT NULL UNIQUE,
  type         TEXT NOT NULL,
  key          TEXT NOT NULL,
  payload      JSONB NOT NULL,
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  published_at TIMESTAMPTZ
);
