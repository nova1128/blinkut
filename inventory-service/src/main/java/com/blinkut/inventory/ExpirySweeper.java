package com.blinkut.inventory;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ExpirySweeper {
    private static final Logger log = LoggerFactory.getLogger(ExpirySweeper.class);
    private final JdbcTemplate db;
    private final InventoryService inventory;

    public ExpirySweeper(JdbcTemplate db, InventoryService inventory) {
        this.db = db;
        this.inventory = inventory;
    }

    @Scheduled(fixedDelay = 1000)
    public void sweep() {
        for (UUID id : db.queryForList("""
                SELECT id FROM reservation WHERE status = 'HELD' AND expires_at <= now()
                ORDER BY expires_at LIMIT 500
                """, UUID.class)) {
            try {
                inventory.release(id, "expired", "sweeper-" + id);
            } catch (RuntimeException e) {
                log.warn("expiry skipped for {}: {}", id, e.getMessage());
            }
        }
    }
}
