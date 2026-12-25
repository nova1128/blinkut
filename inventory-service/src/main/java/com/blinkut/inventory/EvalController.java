package com.blinkut.inventory;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Test hook. Exists only when EVAL_ENABLED=true. */
@RestController
@ConditionalOnProperty(name = "app.eval-enabled", havingValue = "true")
public class EvalController {
    record SetupRequest(String storeId, String productId, int stock, int users) {}
    record User(String id, String token) {}
    record SetupResponse(List<User> users) {}

    private final JdbcTemplate db;
    private final JwtService jwt;

    private final InventoryService inventory;

    public EvalController(JdbcTemplate db, JwtService jwt, InventoryService inventory) {
        this.inventory = inventory;
        this.db = db;
        this.jwt = jwt;
    }

    @PostMapping("/api/eval/setup")
    @Transactional
    public SetupResponse setup(@RequestBody SetupRequest r) {
        if (r.storeId() == null || r.productId() == null || r.stock() < 0
                || r.users() < 0 || r.users() > 10_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid setup request");
        }
        // Lock the stock row first so reseeding cannot race later reserve calls.
        db.update("""
                INSERT INTO stock (store_id, product_id, available) VALUES (?, ?, ?)
                ON CONFLICT (store_id, product_id)
                DO UPDATE SET available = EXCLUDED.available, version = stock.version + 1
                """, r.storeId(), r.productId(), r.stock());
        db.update("DELETE FROM reservation WHERE store_id = ? AND product_id = ?",
                r.storeId(), r.productId());
        inventory.announceSeed(r.storeId(), r.productId(), "seed-" + UUID.randomUUID());

        List<User> users = IntStream.range(0, r.users()).mapToObj(i -> {
            String id = UUID.randomUUID().toString();
            return new User(id, jwt.issue(id));
        }).toList();
        return new SetupResponse(users);
    }
}
