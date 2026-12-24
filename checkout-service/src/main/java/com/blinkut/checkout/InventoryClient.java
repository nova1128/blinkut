package com.blinkut.checkout;

import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

@Component
public class InventoryClient {
    public record Reservation(String userId, String status) {}

    private final RestClient http;

    public InventoryClient(RestClient.Builder builder,
                           @Value("${app.inventory-url}") String url,
                           @Value("${app.internal-token}") String token) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(1));
        factory.setReadTimeout(Duration.ofSeconds(2));
        this.http = builder.requestFactory(factory).baseUrl(url)
                .defaultHeader("X-Internal-Token", token).build();
    }

    /** Returns null if the reservation does not exist. */
    public Reservation find(UUID id) {
        try {
            return http.get().uri("/internal/reservations/{id}", id).retrieve().body(Reservation.class);
        } catch (HttpClientErrorException.NotFound e) {
            return null;
        }
    }

    /** False means the stock hold is gone for good. Other failures throw and are retried. */
    public boolean confirm(UUID id, String correlationId) {
        return call("confirm", id, correlationId);
    }

    public void release(UUID id, String correlationId) {
        call("release", id, correlationId);
    }

    private boolean call(String action, UUID id, String correlationId) {
        try {
            http.post().uri("/internal/reservations/{id}/{action}", id, action)
                    .header("X-Correlation-Id", correlationId).retrieve().toBodilessEntity();
            return true;
        } catch (HttpClientErrorException.NotFound | HttpClientErrorException.Conflict e) {
            return false;
        }
    }
}
