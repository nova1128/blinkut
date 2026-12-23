# Events

Status: events are written to the outbox. The Kafka relay is not implemented yet.
Key: `storeId:productId` (ordering per product).

Envelope: `{event_id, type, occurred_at, correlation_id, version, data}`

| type | data |
|---|---|
| StockReserved | reservation_id, store_id, product_id, qty, available |
| StockReleased | reservation_id, store_id, product_id, qty, available, reason |
| ReservationConfirmed | reservation_id, store_id, product_id, qty, available |

`version` is the stock row version; consumers ignore older versions.
