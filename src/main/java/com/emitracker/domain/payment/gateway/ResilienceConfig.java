package com.emitracker.domain.payment.gateway;

import java.time.Duration;
import java.util.Objects;

/**
 * Tuning for {@link ResilientPaymentGateway}.
 *
 * @param maxAttempts      tries per call, including the first
 * @param failureThreshold consecutive temporary failures that open the circuit
 * @param openDuration     how long the circuit stays open before one trial call is allowed
 * @param backoff          pause before retry n is {@code backoff x n}
 */
public record ResilienceConfig(int maxAttempts, int failureThreshold, Duration openDuration, Duration backoff) {

    public ResilienceConfig {
        Objects.requireNonNull(openDuration, "openDuration must not be null");
        Objects.requireNonNull(backoff, "backoff must not be null");
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        if (failureThreshold < 1) {
            throw new IllegalArgumentException("failureThreshold must be >= 1");
        }
        if (openDuration.isNegative() || backoff.isNegative()) {
            throw new IllegalArgumentException("durations must not be negative");
        }
    }

    public static ResilienceConfig defaults() {
        return new ResilienceConfig(3, 5, Duration.ofSeconds(30), Duration.ofMillis(200));
    }
}
