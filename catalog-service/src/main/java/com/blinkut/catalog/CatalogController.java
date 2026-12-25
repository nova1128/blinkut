package com.blinkut.catalog;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class CatalogController {
    private final ReadModel model;
    private final JdbcTemplate db;
    private final ConsumerFactory<String, String> consumers;
    private final byte[] token;

    public CatalogController(ReadModel model, JdbcTemplate db, ConsumerFactory<String, String> consumers,
                             @Value("${app.internal-token}") String token) {
        this.model = model;
        this.db = db;
        this.consumers = consumers;
        this.token = token.getBytes(StandardCharsets.UTF_8);
    }

    @GetMapping("/api/stores/{storeId}/products")
    public List<Map<String, Object>> products(@PathVariable String storeId) {
        return model.products(storeId);
    }

    /** Rebuilds the read model from the first event. */
    @PostMapping("/internal/catalog/replay")
    public Map<String, Integer> replay(@RequestHeader(value = "X-Internal-Token", required = false) String t) {
        require(t);
        try (var consumer = consumers.createConsumer("replay-" + UUID.randomUUID(), "replay")) {
            var partitions = consumer.partitionsFor("inventory-events").stream()
                    .map(p -> new TopicPartition(p.topic(), p.partition())).toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            var end = consumer.endOffsets(partitions);
            db.update("DELETE FROM product_view");
            int count = 0;
            long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
            while (partitions.stream().anyMatch(p -> consumer.position(p) < end.get(p))) {
                if (System.nanoTime() > deadline) {
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "replay timed out");
                }
                for (var record : consumer.poll(Duration.ofMillis(500))) {
                    try {
                        model.apply(record.value());
                        count++;
                    } catch (IllegalArgumentException bad) {
                        // already handled by the dead-letter path
                    }
                }
            }
            return Map.of("replayed", count);
        }
    }

    @PostMapping("/internal/catalog/dead-letters/replay")
    public Map<String, Integer> replayDeadLetters(
            @RequestHeader(value = "X-Internal-Token", required = false) String t) {
        require(t);
        int ok = 0;
        int failed = 0;
        for (var row : db.queryForList("SELECT id, payload FROM dead_letter ORDER BY id LIMIT 500")) {
            try {
                model.apply((String) row.get("payload"));
                db.update("DELETE FROM dead_letter WHERE id = ?", row.get("id"));
                ok++;
            } catch (RuntimeException e) {
                failed++;
            }
        }
        return Map.of("replayed", ok, "failed", failed);
    }

    private void require(String t) {
        if (t == null || !MessageDigest.isEqual(token, t.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }
}
