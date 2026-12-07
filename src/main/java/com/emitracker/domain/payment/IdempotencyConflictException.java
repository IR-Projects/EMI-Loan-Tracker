package com.emitracker.domain.payment;

/**
 * The same idempotency key was used for a different payment. Replaying a request is fine;
 * reusing its key for something else is a client bug, and silently accepting it could hide a
 * lost or altered payment, so it is rejected.
 */
public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException(String message) {
        super(message);
    }
}
