package com.blinkut.inventory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class InventoryController {
    record ReserveRequest(String storeId, String productId, int qty, Boolean allowNearby) {}

    private final InventoryService inventory;
    private final Admission admission;
    private final JwtService jwt;
    private final JdbcTemplate db;
    private final byte[] internalToken;

    public InventoryController(InventoryService inventory, JwtService jwt, JdbcTemplate db, Admission admission,
                               @Value("${app.internal-token}") String internalToken) {
        if (internalToken.length() < 16) {
            throw new IllegalStateException("INTERNAL_TOKEN must be at least 16 characters");
        }
        this.inventory = inventory;
        this.admission = admission;
        this.jwt = jwt;
        this.db = db;
        this.internalToken = internalToken.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping("/api/cart/reserve")
    public InventoryService.Reservation reserve(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
            @RequestBody ReserveRequest r) {
        String user = jwt.verify(auth);
        if (r.storeId() == null || r.productId() == null || r.qty() < 1 || r.qty() > 10) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid reserve request");
        }
        return admission.run(user, r.storeId(), r.productId(), () -> inventory.reserve(
                user, r.storeId(), r.productId(), r.qty(),
                Boolean.TRUE.equals(r.allowNearby()), orNew(correlationId)));
    }

    @GetMapping("/internal/reservations/{id}")
    public Map<String, Object> reservation(
            @PathVariable UUID id,
            @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        requireInternal(token);
        return db.queryForList("SELECT user_id, status FROM reservation WHERE id = ?", id)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @PostMapping("/internal/reservations/{id}/confirm")
    public void confirm(@PathVariable UUID id,
                        @RequestHeader(value = "X-Internal-Token", required = false) String token,
                        @RequestHeader(value = "X-Correlation-Id", required = false) String cid) {
        requireInternal(token);
        inventory.confirm(id, orNew(cid));
    }

    @PostMapping("/internal/reservations/{id}/release")
    public void release(@PathVariable UUID id,
                        @RequestHeader(value = "X-Internal-Token", required = false) String token,
                        @RequestHeader(value = "X-Correlation-Id", required = false) String cid) {
        requireInternal(token);
        inventory.release(id, "cancelled", orNew(cid));
    }

    /** Bonus: restock suggestions from confirmed sales in the recent window. */
    @GetMapping("/internal/stores/{storeId}/restock-suggestions")
    public List<Map<String, Object>> restock(
            @PathVariable String storeId,
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestParam(name = "window_minutes", defaultValue = "60") int window,
            @RequestParam(name = "cover_hours", defaultValue = "4") int cover) {
        requireInternal(token);
        if (window < 1 || window > 10_080 || cover < 1 || cover > 168) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return db.queryForList("""
                SELECT k.product_id, k.available,
                       (sum(r.qty) * 60.0 / ?)::float8 AS sold_per_hour,
                       greatest(0, ceil(sum(r.qty) * 60.0 / ? * ?) - k.available)::int AS suggested_qty
                FROM stock k
                JOIN reservation r ON r.store_id = k.store_id AND r.product_id = k.product_id
                WHERE k.store_id = ? AND r.status = 'CONFIRMED'
                  AND r.confirmed_at > now() - make_interval(mins => ?)
                GROUP BY k.product_id, k.available
                ORDER BY suggested_qty DESC
                """, window, window, cover, storeId, window);
    }

    /** Public, read-only view of the restock suggestions (last 60 minutes, 4 hours of cover). */
    @GetMapping("/api/stores/{storeId}/restock-suggestions")
    public List<Map<String, Object>> publicRestock(@PathVariable String storeId) {
        return restock(storeId, new String(internalToken, StandardCharsets.UTF_8), 60, 4);
    }

    private void requireInternal(String token) {
        if (token == null || !MessageDigest.isEqual(internalToken, token.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }

    private static String orNew(String correlationId) {
        return Objects.requireNonNullElseGet(correlationId, () -> UUID.randomUUID().toString());
    }
}
