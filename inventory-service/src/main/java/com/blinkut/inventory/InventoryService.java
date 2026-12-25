package com.blinkut.inventory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InventoryService {
    public record Reservation(UUID reservationId, String storeId, String expiresAt) {}
    private record Level(int available, long version) {}
    private record Held(String storeId, String productId, int qty) {}

    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final int ttlSeconds;

    public InventoryService(JdbcTemplate db, ObjectMapper json,
                            @Value("${app.reservation-ttl-seconds}") int ttlSeconds) {
        this.db = db;
        this.json = json;
        this.ttlSeconds = ttlSeconds;
    }

    @Transactional
    public Reservation reserve(String userId, String storeId, String productId, int qty,
                               boolean allowNearby, String correlationId) {
        String chosen = storeId;
        Level level = take(chosen, productId, qty);
        if (level == null && allowNearby) {
            for (String candidate : nearby(storeId, productId, qty)) {
                level = take(candidate, productId, qty);
                if (level != null) {
                    chosen = candidate;
                    break;
                }
            }
        }
        if (level == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "sold out");
        }
        UUID id = UUID.randomUUID();
        OffsetDateTime expires = db.queryForObject("""
                INSERT INTO reservation (id, user_id, store_id, product_id, qty, status, expires_at)
                VALUES (?, ?, ?, ?, ?, 'HELD', now() + make_interval(secs => ?))
                RETURNING expires_at
                """, OffsetDateTime.class, id, userId, chosen, productId, qty, ttlSeconds);
        publish("StockReserved", id, new Held(chosen, productId, qty), level, correlationId, null);
        return new Reservation(id, chosen, expires.toString());
    }

    /** Announces a seeded stock level. Call inside the seeding transaction. */
    public void announceSeed(String storeId, String productId, String correlationId) {
        Held h = new Held(storeId, productId, 0);
        publish("StockSeeded", null, h, addStock(h, 0), correlationId, null);
    }

    /** Idempotent. 409 if the reservation expired or was released. */
    @Transactional
    public void confirm(UUID id, String correlationId) {
        List<Held> rows = db.query("""
                UPDATE reservation SET status = 'CONFIRMED', confirmed_at = now()
                WHERE id = ? AND status = 'HELD' AND expires_at > now()
                RETURNING store_id, product_id, qty
                """, (rs, i) -> new Held(rs.getString(1), rs.getString(2), rs.getInt(3)), id);
        if (rows.isEmpty()) {
            if (!"CONFIRMED".equals(status(id))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "reservation not active");
            }
            return;
        }
        Held h = rows.get(0);
        publish("ReservationConfirmed", id, h, addStock(h, 0), correlationId, null);
    }

    /** Idempotent. Only a HELD reservation returns stock, so it is returned once. */
    @Transactional
    public void release(UUID id, String reason, String correlationId) {
        List<Held> rows = db.query("""
                UPDATE reservation SET status = 'RELEASED' WHERE id = ? AND status = 'HELD'
                RETURNING store_id, product_id, qty
                """, (rs, i) -> new Held(rs.getString(1), rs.getString(2), rs.getInt(3)), id);
        if (rows.isEmpty()) {
            if (!"RELEASED".equals(status(id))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "reservation not releasable");
            }
            return;
        }
        Held h = rows.get(0);
        publish("StockReleased", id, h, addStock(h, h.qty()), correlationId, reason);
    }

    private String status(UUID id) {
        return db.queryForList("SELECT status FROM reservation WHERE id = ?", String.class, id)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** The row lock taken by this UPDATE is what prevents oversell. */
    private Level take(String storeId, String productId, int qty) {
        return db.query("""
                UPDATE stock SET available = available - ?, version = version + 1
                WHERE store_id = ? AND product_id = ? AND available >= ?
                RETURNING available, version
                """, (rs, i) -> new Level(rs.getInt(1), rs.getLong(2)), qty, storeId, productId, qty)
                .stream().findFirst().orElse(null);
    }

    private Level addStock(Held h, int qty) {
        return db.queryForObject("""
                UPDATE stock SET available = available + ?, version = version + 1
                WHERE store_id = ? AND product_id = ? RETURNING available, version
                """, (rs, i) -> new Level(rs.getInt(1), rs.getLong(2)), qty, h.storeId(), h.productId());
    }

    private List<String> nearby(String storeId, String productId, int qty) {
        return db.queryForList("""
                SELECT s.store_id FROM store o
                JOIN store s ON s.store_id <> o.store_id
                JOIN stock k ON k.store_id = s.store_id
                WHERE o.store_id = ? AND k.product_id = ? AND k.available >= ?
                ORDER BY power(s.lat - o.lat, 2) + power((s.lng - o.lng) * cos(radians(o.lat)), 2)
                LIMIT 3
                """, String.class, storeId, productId, qty);
    }

    private void publish(String type, UUID reservationId, Held h, Level level,
                         String correlationId, String reason) {
        UUID eventId = UUID.randomUUID();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("reservation_id", reservationId);
        data.put("store_id", h.storeId());
        data.put("product_id", h.productId());
        data.put("qty", h.qty());
        data.put("available", level.available());
        if (reason != null) data.put("reason", reason);
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event_id", eventId);
        event.put("type", type);
        event.put("occurred_at", Instant.now().toString());
        event.put("correlation_id", correlationId);
        event.put("version", level.version());
        event.put("data", data);
        try {
            db.update("INSERT INTO outbox (event_id, type, key, payload) VALUES (?, ?, ?, ?::jsonb)",
                    eventId, type, h.storeId() + ":" + h.productId(), json.writeValueAsString(event));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
