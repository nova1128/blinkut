package com.blinkut.catalog;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class EventConsumer {
    private final ReadModel model;

    public EventConsumer(ReadModel model) {
        this.model = model;
    }

    @KafkaListener(topics = "inventory-events")
    public void on(String event) {
        model.apply(event);
    }

    /** After 3 retries the event is parked in dead_letter instead of blocking the partition. */
    @Bean
    DefaultErrorHandler errorHandler(JdbcTemplate db) {
        return new DefaultErrorHandler((record, error) -> db.update(
                "INSERT INTO dead_letter (payload, error) VALUES (?, ?)",
                String.valueOf(record.value()), String.valueOf(error.getMessage())),
                new FixedBackOff(500, 3));
    }
}
