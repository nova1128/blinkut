package com.blinkut.inventory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;

/** Publishes outbox rows in order. At-least-once: consumers must tolerate duplicates. Run one instance. */
@Configuration
@ConditionalOnProperty(name = "app.relay-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {
    static final String TOPIC = "inventory-events";
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private record Row(long id, String key, String payload) {}

    private final JdbcTemplate db;
    private final KafkaTemplate<String, String> kafka;

    public OutboxRelay(JdbcTemplate db, KafkaTemplate<String, String> kafka) {
        this.db = db;
        this.kafka = kafka;
    }

    @Bean
    NewTopic inventoryEvents() {
        // keep events forever so the read model can be rebuilt
        return TopicBuilder.name(TOPIC).partitions(6).replicas(1).config("retention.ms", "-1").build();
    }

    @Scheduled(fixedDelay = 200)
    public void publish() {
        List<Row> rows = db.query("""
                SELECT id, key, payload::text FROM outbox WHERE published_at IS NULL ORDER BY id LIMIT 500
                """, (rs, i) -> new Row(rs.getLong(1), rs.getString(2), rs.getString(3)));
        List<CompletableFuture<?>> sent = new ArrayList<>();
        for (Row r : rows) {
            sent.add(kafka.send(TOPIC, r.key(), r.payload()));
        }
        for (int i = 0; i < sent.size(); i++) {
            try {
                sent.get(i).get(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.warn("publish failed, will retry from outbox id {}: {}", rows.get(i).id(), e.getMessage());
                return;
            }
            db.update("UPDATE outbox SET published_at = now() WHERE id = ?", rows.get(i).id());
        }
    }
}
