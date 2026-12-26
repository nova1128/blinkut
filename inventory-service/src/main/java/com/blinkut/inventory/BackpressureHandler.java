package com.blinkut.inventory;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Sheds load with 429 instead of queueing without limit. */
@RestControllerAdvice
public class BackpressureHandler {
    @ExceptionHandler(Busy.class)
    ResponseEntity<Map<String, String>> busy(Busy e) {
        return shed(e.retryAfterSeconds);
    }

    @ExceptionHandler({CannotCreateTransactionException.class, CannotGetJdbcConnectionException.class})
    ResponseEntity<Map<String, String>> databaseSaturated(Exception e) {
        return shed(1);
    }

    private static ResponseEntity<Map<String, String>> shed(int seconds) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", String.valueOf(seconds))
                .body(Map.of("error", "busy"));
    }
}
