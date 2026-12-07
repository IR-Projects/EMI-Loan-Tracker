package com.emitracker.domain.payment.webhook;

import com.emitracker.domain.Money;
import com.emitracker.domain.event.InMemoryEventBus;
import com.emitracker.domain.ledger.InMemoryLedgerRepository;
import com.emitracker.domain.payment.Dues;
import com.emitracker.domain.payment.PaymentAllocator;
import com.emitracker.domain.payment.PaymentResult;
import com.emitracker.domain.payment.PaymentService;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class WebhookHandlerTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private static final Instant NOW = Instant.parse("2026-03-01T12:00:00Z");

    private final UUID loanId = UUID.randomUUID();
    private final InMemoryLedgerRepository ledger = new InMemoryLedgerRepository();
    private final WebhookSignatureVerifier verifier =
            new WebhookSignatureVerifier("test-secret".getBytes(StandardCharsets.UTF_8));
    private final PaymentService payments =
            new PaymentService(ledger, new PaymentAllocator(), new InMemoryEventBus());
    private final WebhookHandler handler = new WebhookHandler(
            verifier, payments,
            id -> new Dues(Money.zero(TRY), Money.ofMinor(1_000, TRY), Money.ofMinor(9_000, TRY)),
            Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));

    private WebhookPayload signed(String eventId, long amount, String currency, Instant at) {
        String sig = verifier.sign(eventId, loanId, amount, currency, at.getEpochSecond());
        return new WebhookPayload(eventId, loanId, amount, currency, at.getEpochSecond(), sig);
    }

    @Test
    void validWebhook_recordsThePayment() {
        PaymentResult result = handler.handle(signed("evt-1", 1_500, "TRY", NOW));

        assertEquals(PaymentResult.Status.RECORDED, result.status());
        assertEquals(1, ledger.size());
        assertEquals("webhook:evt-1", ledger.findByLoanId(loanId).get(0).idempotencyKey());
    }

    @Test
    void sameEventDeliveredTwice_creditsTheLoanOnce() {
        WebhookPayload payload = signed("evt-1", 1_500, "TRY", NOW);

        handler.handle(payload);
        PaymentResult second = handler.handle(payload);

        assertTrue(second.isDuplicate());
        assertEquals(1, ledger.size());
    }

    @Test
    void forgedSignature_isRejected_andNothingIsWritten() {
        WebhookPayload forged = new WebhookPayload("evt-1", loanId, 1_500, "TRY", NOW.getEpochSecond(), "deadbeef");

        assertThrows(WebhookRejectedException.class, () -> handler.handle(forged));
        assertEquals(0, ledger.size());
    }

    @Test
    void tamperedAmount_failsTheSignatureCheck() {
        WebhookPayload original = signed("evt-1", 1_500, "TRY", NOW);
        WebhookPayload tampered = new WebhookPayload(original.eventId(), loanId, 150_000, "TRY",
                original.timestampEpochSeconds(), original.signature());

        assertThrows(WebhookRejectedException.class, () -> handler.handle(tampered));
        assertEquals(0, ledger.size());
    }

    @Test
    void signatureFromADifferentSecret_isRejected() {
        WebhookSignatureVerifier attacker =
                new WebhookSignatureVerifier("guessed-secret".getBytes(StandardCharsets.UTF_8));
        String sig = attacker.sign("evt-1", loanId, 1_500, "TRY", NOW.getEpochSecond());
        WebhookPayload payload = new WebhookPayload("evt-1", loanId, 1_500, "TRY", NOW.getEpochSecond(), sig);

        assertThrows(WebhookRejectedException.class, () -> handler.handle(payload));
    }

    @Test
    void oldMessage_isRejected_soCapturedWebhooksCannotBeReplayedLater() {
        WebhookPayload old = signed("evt-1", 1_500, "TRY", NOW.minus(Duration.ofMinutes(6)));

        assertThrows(WebhookRejectedException.class, () -> handler.handle(old));
        assertEquals(0, ledger.size());
    }

    @Test
    void messageFromTheFuture_isRejectedToo() {
        WebhookPayload future = signed("evt-1", 1_500, "TRY", NOW.plus(Duration.ofMinutes(6)));

        assertThrows(WebhookRejectedException.class, () -> handler.handle(future));
    }

    @Test
    void messageJustInsideTheWindow_isAccepted() {
        WebhookPayload edge = signed("evt-1", 1_500, "TRY", NOW.minus(Duration.ofMinutes(5)));

        assertEquals(PaymentResult.Status.RECORDED, handler.handle(edge).status());
    }

    @Test
    void unknownCurrency_isRejected() {
        assertThrows(WebhookRejectedException.class, () -> handler.handle(signed("evt-1", 1_500, "XXQ", NOW)));
    }

    @Test
    void nonPositiveAmount_isRejected() {
        assertThrows(WebhookRejectedException.class, () -> handler.handle(signed("evt-1", 0, "TRY", NOW)));
        assertThrows(WebhookRejectedException.class, () -> handler.handle(signed("evt-2", -5, "TRY", NOW)));
    }

    @Test
    void verifier_handlesMissingFieldsWithoutThrowing() {
        assertFalse(verifier.verify(null));
        assertFalse(verifier.verify(new WebhookPayload(null, loanId, 1, "TRY", 0, "x")));
        assertFalse(verifier.verify(new WebhookPayload("e", loanId, 1, "TRY", 0, null)));
    }

    @Test
    void verifier_rejectsAnEmptySecret() {
        assertThrows(IllegalArgumentException.class, () -> new WebhookSignatureVerifier(new byte[0]));
    }
}
