package com.blinkut.catalog;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class ReadModel {
    private final JdbcTemplate db;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    public ReadModel(JdbcTemplate db, StringRedisTemplate redis, ObjectMapper json) {
        this.db = db;
        this.redis = redis;
        this.json = json;
    }

    /** Idempotent and order-safe: older or repeated versions change nothing. */
    public void apply(String event) {
        JsonNode n;
        try {
            n = json.readTree(event);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("bad event", e);
        }
        JsonNode d = n.path("data");
        if (!d.hasNonNull("store_id") || !d.hasNonNull("product_id")
                || !d.hasNonNull("available") || !n.hasNonNull("version")) {
            throw new IllegalArgumentException("event is missing fields");
        }
        String store = d.get("store_id").asText();
        db.update("""
                INSERT INTO product_view (store_id, product_id, stock, version) VALUES (?, ?, ?, ?)
                ON CONFLICT (store_id, product_id)
                DO UPDATE SET stock = EXCLUDED.stock, version = EXCLUDED.version
                WHERE product_view.version < EXCLUDED.version
                """, store, d.get("product_id").asText(), d.get("available").asInt(), n.get("version").asLong());
        try {
            redis.delete(cacheKey(store));
        } catch (RuntimeException ignored) {
            // the short TTL bounds staleness if Redis is unavailable
        }
    }

    public List<Map<String, Object>> products(String storeId) {
        try {
            String hit = redis.opsForValue().get(cacheKey(storeId));
            if (hit != null) return json.readValue(hit, new TypeReference<>() {});
        } catch (RuntimeException | JsonProcessingException ignored) {
            // fall back to the database
        }
        var rows = db.queryForList(
                "SELECT product_id, stock, version FROM product_view WHERE store_id = ? ORDER BY product_id",
                storeId);
        try {
            redis.opsForValue().set(cacheKey(storeId), json.writeValueAsString(rows), Duration.ofSeconds(5));
        } catch (RuntimeException | JsonProcessingException ignored) {
            // caching is optional
        }
        return rows;
    }

    private static String cacheKey(String storeId) {
        return "products:" + storeId;
    }
}
