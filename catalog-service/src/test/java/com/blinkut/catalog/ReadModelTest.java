package com.blinkut.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest(properties = {
        "app.internal-token=test-internal-token",
        "spring.kafka.listener.auto-startup=false",
        "spring.datasource.password=unused"})
class ReadModelTest {
    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired ReadModel model;

    private static String event(int version, int available) {
        return "{\"version\":%d,\"data\":{\"store_id\":\"t\",\"product_id\":\"p\",\"available\":%d}}"
                .formatted(version, available);
    }

    @Test
    void ignoresDuplicateAndOldEvents() {
        model.apply(event(2, 8));
        model.apply(event(2, 8));
        model.apply(event(1, 10));
        assertEquals(8, model.products("t").get(0).get("stock"));
    }
}
