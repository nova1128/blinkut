package com.blinkut.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class JwtServiceTest {
    @Test
    void issuesThreePartToken() {
        assertEquals(3, new JwtService("x".repeat(32)).issue("u1").split("\\.").length);
    }

    @Test
    void rejectsShortSecret() {
        assertThrows(IllegalStateException.class, () -> new JwtService("short"));
    }
}
