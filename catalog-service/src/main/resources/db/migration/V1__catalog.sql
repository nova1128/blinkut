CREATE TABLE product_view (
  store_id   TEXT NOT NULL,
  product_id TEXT NOT NULL,
  stock      INT NOT NULL,
  version    BIGINT NOT NULL,
  PRIMARY KEY (store_id, product_id)
);
CREATE TABLE dead_letter (
  id      BIGSERIAL PRIMARY KEY,
  payload TEXT NOT NULL,
  error   TEXT NOT NULL
);
