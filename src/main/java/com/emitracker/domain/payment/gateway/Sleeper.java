package com.emitracker.domain.payment.gateway;

import java.time.Duration;

/** Pauses the current thread. A seam so tests can run retries instantly. */
@FunctionalInterface
public interface Sleeper {

    void sleep(Duration duration);

    Sleeper THREAD = duration -> {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GatewayUnavailableException("interrupted while waiting to retry", e);
        }
    };
}
