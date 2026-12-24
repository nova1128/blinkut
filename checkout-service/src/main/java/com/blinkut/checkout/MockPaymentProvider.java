package com.blinkut.checkout;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Stands in for a real gateway: delayed, signed, sometimes failing or duplicated webhooks. */
@Component
public class MockPaymentProvider {
    private final ScheduledExecutorService timer = Executors.newScheduledThreadPool(4);
    private final HttpClient http = HttpClient.newHttpClient();
    private final Signatures signatures;
    private final ObjectMapper json;
    private final URI webhook;
    private final double failureRate;

    public MockPaymentProvider(Signatures signatures, ObjectMapper json,
                               @Value("${app.webhook-url}") URI webhook,
                               @Value("${app.payment-failure-rate}") double failureRate) {
        this.signatures = signatures;
        this.json = json;
        this.webhook = webhook;
        this.failureRate = failureRate;
    }

    public void charge(UUID orderId) {
        var random = ThreadLocalRandom.current();
        String status = random.nextDouble() < failureRate ? "FAILED" : "SUCCEEDED";
        byte[] body;
        try {
            body = json.writeValueAsBytes(Map.of(
                    "event_id", UUID.randomUUID().toString(),
                    "order_id", orderId.toString(),
                    "status", status));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        long delay = random.nextLong(500, 3000);
        timer.schedule(() -> send(body), delay, TimeUnit.MILLISECONDS);
        if (random.nextDouble() < 0.05) {
            timer.schedule(() -> send(body), delay + 500, TimeUnit.MILLISECONDS);
        }
    }

    private void send(byte[] body) {
        var request = HttpRequest.newBuilder(webhook)
                .header("Content-Type", "application/json")
                .header("X-Signature", signatures.sign(Instant.now().getEpochSecond(), body))
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        http.sendAsync(request, HttpResponse.BodyHandlers.discarding());
    }

    @PreDestroy
    void stop() {
        timer.shutdownNow();
    }
}
