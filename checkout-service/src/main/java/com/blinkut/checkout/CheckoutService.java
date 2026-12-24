package com.blinkut.checkout;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CheckoutService {
    public record Order(UUID id, String status, UUID reservationId) {}

    private static final String SELECT = "SELECT id, status, reservation_id FROM orders ";
    private final JdbcTemplate db;
    private final InventoryClient inventory;
    private final MockPaymentProvider payments;

    public CheckoutService(JdbcTemplate db, InventoryClient inventory, MockPaymentProvider payments) {
        this.db = db;
        this.inventory = inventory;
        this.payments = payments;
    }

    public Order checkout(String userId, String key, UUID reservationId, String correlationId) {
        Order existing = byKey(userId, key);
        if (existing != null) return replay(existing, reservationId);

        var reservation = inventory.find(reservationId);
        if (reservation == null || !reservation.userId().equals(userId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "reservation not found");
        }
        if (!"HELD".equals(reservation.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "reservation not active");
        }
        UUID id = UUID.randomUUID();
        int inserted = db.update("""
                INSERT INTO orders (id, user_id, idempotency_key, reservation_id, status, correlation_id)
                VALUES (?, ?, ?, ?, 'PENDING_PAYMENT', ?) ON CONFLICT DO NOTHING
                """, id, userId, key, reservationId, correlationId);
        if (inserted == 0) {
            existing = byKey(userId, key);
            if (existing != null) return replay(existing, reservationId);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "reservation already checked out");
        }
        payments.charge(id);
        return new Order(id, "PENDING_PAYMENT", reservationId);
    }

    public Order find(String userId, UUID id) {
        return query(SELECT + "WHERE id = ? AND user_id = ?", id, userId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Only records the outcome. SagaWorker does the calls to inventory. */
    @Transactional
    public void paymentResult(String eventId, UUID orderId, boolean success) {
        List<String> status = db.queryForList(
                "SELECT status FROM orders WHERE id = ? FOR UPDATE", String.class, orderId);
        if (status.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown order");
        }
        int fresh = db.update("""
                INSERT INTO payment_event (event_id, order_id) VALUES (?, ?) ON CONFLICT DO NOTHING
                """, eventId, orderId);
        if (fresh == 0) return;
        String current = status.get(0);
        if (current.equals("PENDING_PAYMENT")) {
            move(orderId, current, success ? "PAID" : "CANCELLING");
        } else if (success && current.equals("CANCELLING")) {
            move(orderId, current, "REFUND_PENDING"); // worker releases the hold first
        } else if (success && current.equals("CANCELLED")) {
            move(orderId, current, "REFUNDED"); // money arrived late: mock refund
        }
    }

    public void move(UUID id, String from, String to) {
        db.update("UPDATE orders SET status = ? WHERE id = ? AND status = ?", to, id, from);
    }

    private Order byKey(String userId, String key) {
        return query(SELECT + "WHERE user_id = ? AND idempotency_key = ?", userId, key)
                .stream().findFirst().orElse(null);
    }

    private List<Order> query(String sql, Object... args) {
        return db.query(sql, (rs, i) -> new Order(rs.getObject(1, UUID.class), rs.getString(2),
                rs.getObject(3, UUID.class)), args);
    }

    private static Order replay(Order existing, UUID reservationId) {
        if (!existing.reservationId().equals(reservationId)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Idempotency-Key was used for a different reservation");
        }
        return existing;
    }
}
