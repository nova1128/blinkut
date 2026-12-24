package com.blinkut.checkout;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class CheckoutController {
    record CheckoutRequest(UUID reservationId) {}

    private final CheckoutService checkout;
    private final JwtService jwt;
    private final Signatures signatures;
    private final ObjectMapper json;

    public CheckoutController(CheckoutService checkout, JwtService jwt, Signatures signatures,
                              ObjectMapper json) {
        this.checkout = checkout;
        this.jwt = jwt;
        this.signatures = signatures;
        this.json = json;
    }

    @PostMapping("/api/checkout")
    public CheckoutService.Order checkout(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
            @RequestBody CheckoutRequest r) {
        String user = jwt.verify(auth);
        if (key == null || key.isBlank() || key.length() > 200 || r.reservationId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "reservation_id and Idempotency-Key are required");
        }
        return checkout.checkout(user, key, r.reservationId(),
                correlationId != null ? correlationId : UUID.randomUUID().toString());
    }

    @GetMapping("/api/orders/{id}")
    public CheckoutService.Order order(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable UUID id) {
        return checkout.find(jwt.verify(auth), id);
    }

    @PostMapping("/api/payments/webhook")
    public void webhook(@RequestHeader(value = "X-Signature", required = false) String signature,
                        @RequestBody byte[] body) {
        if (!signatures.verify(signature, body)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "bad signature");
        }
        String eventId;
        UUID orderId;
        String status;
        try {
            JsonNode n = json.readTree(body);
            eventId = n.path("event_id").asText();
            orderId = UUID.fromString(n.path("order_id").asText());
            status = n.path("status").asText();
        } catch (IOException | IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad payload");
        }
        if (eventId.isBlank() || !(status.equals("SUCCEEDED") || status.equals("FAILED"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad payload");
        }
        checkout.paymentResult(eventId, orderId, status.equals("SUCCEEDED"));
    }
}
