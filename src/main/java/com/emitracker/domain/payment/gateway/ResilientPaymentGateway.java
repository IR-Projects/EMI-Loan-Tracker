package com.emitracker.domain.payment.gateway;

import com.emitracker.domain.Money;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Decorator: wraps any {@link PaymentGateway} with retry and a circuit breaker, without the
 * wrapped gateway knowing.
 *
 * <p><b>Retry.</b> Temporary failures are retried up to {@code maxAttempts} times with a growing
 * pause. A rejection is never retried. The same idempotency key is sent every time, so a charge
 * that succeeded but whose reply was lost is not charged twice.
 *
 * <p><b>Circuit breaker.</b> After {@code failureThreshold} temporary failures in a row the
 * circuit <em>opens</em>: calls fail at once with {@link CircuitOpenException} and the struggling
 * provider is left alone. After {@code openDuration} the circuit goes <em>half-open</em> and lets
 * one trial call through: success closes it again, failure re-opens it.
 *
 * <pre>
 *   CLOSED --(threshold failures)--&gt; OPEN --(openDuration passes)--&gt; HALF_OPEN
 *      ^                                ^                               |
 *      |                                +------(trial fails)------------+
 *      +-----------------------(trial succeeds)-------------------------+
 * </pre>
 *
 * Thread-safe: state changes are synchronized; the network call itself is not.
 */
public final class ResilientPaymentGateway implements PaymentGateway {

    public enum State { CLOSED, OPEN, HALF_OPEN }

    private final PaymentGateway delegate;
    private final ResilienceConfig config;
    private final Clock clock;
    private final Sleeper sleeper;

    private State state = State.CLOSED;
    private int consecutiveFailures = 0;
    private Instant openedAt;

    public ResilientPaymentGateway(PaymentGateway delegate, ResilienceConfig config, Clock clock, Sleeper sleeper) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper must not be null");
    }

    @Override
    public GatewayReceipt charge(String idempotencyKey, Money amount) {
        checkCircuit();

        GatewayUnavailableException last = null;
        for (int attempt = 1; attempt <= config.maxAttempts(); attempt++) {
            try {
                GatewayReceipt receipt = delegate.charge(idempotencyKey, amount);
                recordSuccess();
                return receipt;
            } catch (GatewayRejectedException e) {
                // The provider answered, so it is healthy; the request itself was refused.
                recordSuccess();
                throw e;
            } catch (GatewayUnavailableException e) {
                last = e;
                if (recordFailureAndCheckOpen()) {
                    throw new CircuitOpenException("circuit opened after repeated failures: " + e.getMessage());
                }
                if (attempt < config.maxAttempts()) {
                    sleeper.sleep(config.backoff().multipliedBy(attempt));
                }
            }
        }
        throw last;
    }

    public synchronized State getState() {
        return state;
    }

    private synchronized void checkCircuit() {
        if (state == State.OPEN) {
            Instant reopenAt = openedAt.plus(config.openDuration());
            if (clock.instant().isBefore(reopenAt)) {
                throw new CircuitOpenException("circuit is open; provider is not being called");
            }
            state = State.HALF_OPEN;
        }
    }

    private synchronized void recordSuccess() {
        consecutiveFailures = 0;
        state = State.CLOSED;
        openedAt = null;
    }

    /** @return true if this failure opened (or re-opened) the circuit */
    private synchronized boolean recordFailureAndCheckOpen() {
        consecutiveFailures++;
        if (state == State.HALF_OPEN || consecutiveFailures >= config.failureThreshold()) {
            state = State.OPEN;
            openedAt = clock.instant();
            return true;
        }
        return false;
    }
}
