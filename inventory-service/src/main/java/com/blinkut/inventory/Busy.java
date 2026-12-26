package com.blinkut.inventory;

public class Busy extends RuntimeException {
    final int retryAfterSeconds;

    public Busy(int retryAfterSeconds) {
        super("busy, retry later", null, false, false);
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
