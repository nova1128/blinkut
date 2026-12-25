CREATE TABLE notification (
  event_id       TEXT PRIMARY KEY,
  reservation_id TEXT NOT NULL,
  type           TEXT NOT NULL,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
