package com.emitracker.domain.payment.gateway;

import com.emitracker.domain.Money;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

class ResilientPaymentGatewayTest {

    private static final Money AMOUNT = Money.ofMinor(2_500, Currency.getInstance("TRY"));

    /** A clock the test can move forward. */
    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-03-01T12:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /** A gateway that plays back a script of outcomes and records what it was asked. */
    private static final class ScriptedGateway implements PaymentGateway {
        final List<String> keysSeen = new ArrayList<>();
        private final List<Object> script;
        private int next = 0;

        ScriptedGateway(Object... script) {
            this.script = List.of(script);
        }

        @Override
        public GatewayReceipt charge(String key, Money amount) {
            keysSeen.add(key);
            Object step = script.get(Math.min(next++, script.size() - 1));
            if (step instanceof RuntimeException e) {
                throw e;
            }
            return (GatewayReceipt) step;
        }

        int calls() {
            return keysSeen.size();
        }
    }

    private static final GatewayReceipt OK = new GatewayReceipt("tx-1");
    private static GatewayUnavailableException down() {
        return new GatewayUnavailableException("503");
    }

    private final MutableClock clock = new MutableClock();
    private final List<Duration> pauses = new ArrayList<>();
    private final Sleeper sleeper = pauses::add;
    // 3 attempts, circuit opens after 5 failures in a row, stays open 30 s, backoff 100 ms x attempt
    private final ResilienceConfig config =
            new ResilienceConfig(3, 5, Duration.ofSeconds(30), Duration.ofMillis(100));

    private ResilientPaymentGateway wrap(PaymentGateway gateway) {
        return new ResilientPaymentGateway(gateway, config, clock, sleeper);
    }

    @Test
    void success_needsNoRetry() {
        ScriptedGateway gateway = new ScriptedGateway(OK);

        assertEquals(OK, wrap(gateway).charge("k1", AMOUNT));
        assertEquals(1, gateway.calls());
        assertEquals(0, pauses.size());
    }

    @Test
    void temporaryFailures_areRetried_withGrowingPauses() {
        ScriptedGateway gateway = new ScriptedGateway(down(), down(), OK);

        assertEquals(OK, wrap(gateway).charge("k1", AMOUNT));
        assertEquals(3, gateway.calls());
        assertEquals(List.of(Duration.ofMillis(100), Duration.ofMillis(200)), pauses);
    }

    @Test
    void everyRetry_usesTheSameIdempotencyKey() {
        ScriptedGateway gateway = new ScriptedGateway(down(), down(), OK);

        wrap(gateway).charge("k-same", AMOUNT);

        assertEquals(List.of("k-same", "k-same", "k-same"), gateway.keysSeen);
    }

    @Test
    void afterTheLastAttempt_theFailureIsThrown() {
        ScriptedGateway gateway = new ScriptedGateway(down());

        assertThrows(GatewayUnavailableException.class, () -> wrap(gateway).charge("k1", AMOUNT));
        assertEquals(3, gateway.calls());
    }

    @Test
    void rejection_isNeverRetried() {
        ScriptedGateway gateway = new ScriptedGateway(new GatewayRejectedException("card declined"), OK);

        assertThrows(GatewayRejectedException.class, () -> wrap(gateway).charge("k1", AMOUNT));
        assertEquals(1, gateway.calls());
    }

    @Test
    void circuitOpens_afterTooManyFailuresInARow() {
        ScriptedGateway gateway = new ScriptedGateway(down());
        ResilientPaymentGateway resilient = wrap(gateway);

        assertThrows(GatewayUnavailableException.class, () -> resilient.charge("a", AMOUNT)); // failures 1-3
        assertThrows(CircuitOpenException.class, () -> resilient.charge("b", AMOUNT));        // failures 4-5 -> open

        assertEquals(ResilientPaymentGateway.State.OPEN, resilient.getState());
    }

    @Test
    void openCircuit_refusesCallsWithoutTouchingTheProvider() {
        ScriptedGateway gateway = new ScriptedGateway(down());
        ResilientPaymentGateway resilient = wrap(gateway);
        assertThrows(GatewayUnavailableException.class, () -> resilient.charge("a", AMOUNT));
        assertThrows(CircuitOpenException.class, () -> resilient.charge("b", AMOUNT));
        int callsWhenOpened = gateway.calls();

        assertThrows(CircuitOpenException.class, () -> resilient.charge("c", AMOUNT));

        assertEquals(callsWhenOpened, gateway.calls());
    }

    @Test
    void afterTheOpenPeriod_aTrialCallIsAllowed_andSuccessClosesTheCircuit() {
        ScriptedGateway gateway = new ScriptedGateway(down(), down(), down(), down(), down(), OK);
        ResilientPaymentGateway resilient = wrap(gateway);
        assertThrows(GatewayUnavailableException.class, () -> resilient.charge("a", AMOUNT));
        assertThrows(CircuitOpenException.class, () -> resilient.charge("b", AMOUNT));

        clock.advance(Duration.ofSeconds(31));
        GatewayReceipt receipt = resilient.charge("c", AMOUNT);

        assertEquals(OK, receipt);
        assertEquals(ResilientPaymentGateway.State.CLOSED, resilient.getState());
    }

    @Test
    void aFailedTrial_opensTheCircuitAgainAtOnce() {
        ScriptedGateway gateway = new ScriptedGateway(down());
        ResilientPaymentGateway resilient = wrap(gateway);
        assertThrows(GatewayUnavailableException.class, () -> resilient.charge("a", AMOUNT));
        assertThrows(CircuitOpenException.class, () -> resilient.charge("b", AMOUNT));
        clock.advance(Duration.ofSeconds(31));
        int callsBeforeTrial = gateway.calls();

        assertThrows(CircuitOpenException.class, () -> resilient.charge("c", AMOUNT));

        assertEquals(callsBeforeTrial + 1, gateway.calls()); // exactly one trial call
        assertEquals(ResilientPaymentGateway.State.OPEN, resilient.getState());
    }

    @Test
    void successInBetween_resetsTheFailureCount() {
        ScriptedGateway gateway = new ScriptedGateway(down(), down(), OK, down(), down(), OK);
        ResilientPaymentGateway resilient = wrap(gateway);

        resilient.charge("a", AMOUNT);
        resilient.charge("b", AMOUNT);

        assertEquals(ResilientPaymentGateway.State.CLOSED, resilient.getState());
    }

    @Test
    void configRejectsNonsense() {
        assertThrows(IllegalArgumentException.class,
                () -> new ResilienceConfig(0, 5, Duration.ofSeconds(1), Duration.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> new ResilienceConfig(3, 0, Duration.ofSeconds(1), Duration.ZERO));
    }
}
