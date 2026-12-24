package com.blinkut.checkout;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Drives unfinished orders forward. State lives in the database, so a restart loses nothing. */
@Component
public class SagaWorker {
    private static final Logger log = LoggerFactory.getLogger(SagaWorker.class);
    private record Step(UUID id, UUID reservationId, String status, String correlationId) {}

    private final JdbcTemplate db;
    private final CheckoutService checkout;
    private final InventoryClient inventory;
    private final int timeoutSeconds;

    public SagaWorker(JdbcTemplate db, CheckoutService checkout, InventoryClient inventory,
                      @Value("${app.payment-timeout-seconds}") int timeoutSeconds) {
        this.db = db;
        this.checkout = checkout;
        this.inventory = inventory;
        this.timeoutSeconds = timeoutSeconds;
    }

    @Scheduled(fixedDelayString = "${app.worker-delay-ms}", initialDelayString = "${app.worker-delay-ms}")
    public void run() {
        db.update("""
                UPDATE orders SET status = 'CANCELLING'
                WHERE status = 'PENDING_PAYMENT' AND created_at < now() - make_interval(secs => ?)
                """, timeoutSeconds);
        var steps = db.query("""
                SELECT id, reservation_id, status, correlation_id FROM orders
                WHERE status IN ('PAID','CANCELLING','REFUND_PENDING') ORDER BY created_at LIMIT 200
                """, (rs, i) -> new Step(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                rs.getString(3), rs.getString(4)));
        for (Step s : steps) {
            try {
                if (s.status().equals("PAID")) {
                    boolean ok = inventory.confirm(s.reservationId(), s.correlationId());
                    checkout.move(s.id(), "PAID", ok ? "CONFIRMED" : "REFUNDED");
                } else {
                    inventory.release(s.reservationId(), s.correlationId());
                    checkout.move(s.id(), s.status(),
                            s.status().equals("CANCELLING") ? "CANCELLED" : "REFUNDED");
                }
            } catch (RuntimeException e) {
                log.warn("order {} will be retried (correlation {}): {}",
                        s.id(), s.correlationId(), e.getMessage());
            }
        }
    }
}
