package com.blinkut.checkout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest(properties = {
        "app.jwt-secret=test-secret-test-secret-test-secret",
        "app.internal-token=test-internal-token",
        "app.worker-delay-ms=3600000",
        "spring.datasource.password=unused"})
class SagaTest {
    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @MockitoBean InventoryClient inventory;
    @MockitoBean MockPaymentProvider payments;
    @Autowired CheckoutService checkout;
    @Autowired SagaWorker worker;
    @Autowired Signatures signatures;

    private CheckoutService.Order order(UUID reservation) {
        when(inventory.find(reservation)).thenReturn(new InventoryClient.Reservation("u", "HELD"));
        return checkout.checkout("u", "key-" + reservation, reservation, "test");
    }

    @Test
    void duplicatesDoNotChargeOrConfirmTwice() {
        UUID reservation = UUID.randomUUID();
        var first = order(reservation);
        var retry = checkout.checkout("u", "key-" + reservation, reservation, "test");
        assertEquals(first.id(), retry.id());
        verify(payments, times(1)).charge(first.id());

        when(inventory.confirm(any(), any())).thenReturn(true);
        checkout.paymentResult("e-" + reservation, first.id(), true);
        checkout.paymentResult("e-" + reservation, first.id(), true);
        worker.run();
        worker.run();

        assertEquals("CONFIRMED", checkout.find("u", first.id()).status());
        verify(inventory, times(1)).confirm(reservation, "test");
    }

    @Test
    void failureCompensatesAndLateSuccessIsRefunded() {
        UUID reservation = UUID.randomUUID();
        var o = order(reservation);
        checkout.paymentResult("f-" + reservation, o.id(), false);
        worker.run();
        assertEquals("CANCELLED", checkout.find("u", o.id()).status());
        verify(inventory).release(reservation, "test");

        checkout.paymentResult("late-" + reservation, o.id(), true);
        assertEquals("REFUNDED", checkout.find("u", o.id()).status());
    }

    @Test
    void verifiesSignatures() {
        byte[] body = "{}".getBytes();
        long now = Instant.now().getEpochSecond();
        assertTrue(signatures.verify(signatures.sign(now, body), body));
        assertFalse(signatures.verify(signatures.sign(now - 3600, body), body));
        assertFalse(signatures.verify(signatures.sign(now, body), "{ }".getBytes()));
    }
}
