package com.blinkut.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest(properties = {
        "app.jwt-secret=test-secret-test-secret-test-secret",
        "app.internal-token=test-internal-token",
        "app.relay-enabled=false",
        "spring.datasource.password=unused"})
class InventoryConcurrencyTest {
    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired InventoryService inventory;
    @Autowired JdbcTemplate db;

    @Test
    void neverOversellsAndReleasesOnce() throws Exception {
        db.update("INSERT INTO stock (store_id, product_id, available) VALUES ('t', 'p', 50)");
        List<Callable<UUID>> calls = IntStream.range(0, 300).<Callable<UUID>>mapToObj(i -> () -> {
            try {
                return inventory.reserve("u" + i, "t", "p", 1, false, "test").reservationId();
            } catch (ResponseStatusException soldOut) {
                return null;
            }
        }).toList();

        UUID first = null;
        int won = 0;
        try (var pool = Executors.newFixedThreadPool(32)) {
            for (var f : pool.invokeAll(calls)) {
                if (f.get() != null) {
                    first = f.get();
                    won++;
                }
            }
        }
        assertEquals(50, won);
        assertEquals(0, available());

        inventory.release(first, "cancelled", "test");
        inventory.release(first, "cancelled", "test");
        assertEquals(1, available());
    }

    private int available() {
        return db.queryForObject("SELECT available FROM stock WHERE store_id = 't'", Integer.class);
    }
}
