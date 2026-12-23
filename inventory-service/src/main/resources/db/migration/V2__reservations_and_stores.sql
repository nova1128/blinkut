ALTER TABLE reservation ADD COLUMN confirmed_at TIMESTAMPTZ;
CREATE INDEX reservation_sales ON reservation (store_id, confirmed_at) WHERE status = 'CONFIRMED';

CREATE TABLE store (
  store_id TEXT PRIMARY KEY,
  lat DOUBLE PRECISION NOT NULL,
  lng DOUBLE PRECISION NOT NULL
);
-- demo locations
INSERT INTO store VALUES ('s1', 27.4924, 77.6737), ('s2', 27.5050, 77.6900), ('s3', 27.1767, 78.0081);
