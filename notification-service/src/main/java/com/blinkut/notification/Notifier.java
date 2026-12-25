package com.blinkut.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Mock notifications: recorded and logged once per event. */
@Component
public class Notifier {
    private static final Logger log = LoggerFactory.getLogger(Notifier.class);
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public Notifier(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @KafkaListener(topics = "inventory-events")
    public void on(String event) throws JsonProcessingException {
        JsonNode n = json.readTree(event);
        String type = n.path("type").asText();
        if (!type.equals("ReservationConfirmed") && !type.equals("StockReleased")) return;
        String reservation = n.path("data").path("reservation_id").asText();
        int fresh = db.update("""
                INSERT INTO notification (event_id, reservation_id, type) VALUES (?, ?, ?)
                ON CONFLICT DO NOTHING
                """, n.path("event_id").asText(), reservation, type);
        if (fresh == 1) {
            log.info("notify type={} reservation={} correlation_id={}",
                    type, reservation, n.path("correlation_id").asText());
        }
    }
}
