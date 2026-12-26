package com.blinkut.inventory;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Per-user rate limit plus a first-come waiting room per product.
 * Fails open if Redis is down: PostgreSQL still prevents overselling.
 */
@Component
public class Admission {
    private static final Logger log = LoggerFactory.getLogger(Admission.class);
    private final StringRedisTemplate redis;
    private final int slots;
    private final int userRate;

    public Admission(StringRedisTemplate redis, @Value("${app.waiting-room-slots}") int slots,
                     @Value("${app.user-rate-per-second}") int userRate) {
        this.redis = redis;
        this.slots = slots;
        this.userRate = userRate;
    }

    /** Runs the work if admitted, otherwise throws Busy (429 with Retry-After). */
    public <T> T run(String userId, String storeId, String productId, java.util.function.Supplier<T> work) {
        String queue = "wr:" + storeId + ":" + productId;
        boolean queued = false;
        try {
            String rateKey = "rate:" + userId + ":" + System.currentTimeMillis() / 1000;
            Long hits = redis.opsForValue().increment(rateKey);
            redis.expire(rateKey, Duration.ofSeconds(2));
            if (hits != null && hits > userRate) throw new Busy(1);

            long now = System.currentTimeMillis();
            var zset = redis.opsForZSet();
            // drop people who stopped retrying
            var stale = zset.rangeByScore(queue + ":seen", 0, now - 10_000);
            if (stale != null && !stale.isEmpty()) {
                zset.remove(queue, stale.toArray());
                zset.remove(queue + ":seen", stale.toArray());
            }
            zset.addIfAbsent(queue, userId, now);
            zset.add(queue + ":seen", userId, now);
            redis.expire(queue, Duration.ofMinutes(5));
            redis.expire(queue + ":seen", Duration.ofMinutes(5));
            queued = true;
            Long rank = zset.rank(queue, userId);
            if (rank != null && rank >= slots) {
                queued = false; // keep the place in line
                throw new Busy(1 + (int) Math.min(30, rank / slots));
            }
        } catch (Busy e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("admission control unavailable: {}", e.getMessage());
        }
        try {
            return work.get();
        } finally {
            if (queued) leave(queue, userId);
        }
    }

    private void leave(String queue, String userId) {
        try {
            redis.opsForZSet().remove(queue, userId);
            redis.opsForZSet().remove(queue + ":seen", userId);
        } catch (RuntimeException e) {
            log.warn("could not leave waiting room: {}", e.getMessage());
        }
    }
}
