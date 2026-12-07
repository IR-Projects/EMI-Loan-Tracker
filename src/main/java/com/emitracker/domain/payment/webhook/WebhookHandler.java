package com.emitracker.domain.payment.webhook;

import com.emitracker.domain.Money;
import com.emitracker.domain.payment.DuesProvider;
import com.emitracker.domain.payment.PaymentCommand;
import com.emitracker.domain.payment.PaymentResult;
import com.emitracker.domain.payment.PaymentService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.Objects;

/**
 * Receives "payment succeeded" webhooks from the provider.
 *
 * <p>Three defences, in order:
 * <ol>
 *   <li><b>Authenticity:</b> the HMAC signature must match, or the message is rejected.</li>
 *   <li><b>Freshness:</b> messages older (or further in the future) than the tolerance are
 *       rejected, so a captured message cannot be replayed later.</li>
 *   <li><b>Idempotency:</b> providers deliver at least once, so the same event can arrive twice.
 *       The provider's event id becomes the idempotency key, so the second delivery is a harmless
 *       {@code DUPLICATE} and the loan is never credited twice.</li>
 * </ol>
 */
public final class WebhookHandler {

    private final WebhookSignatureVerifier verifier;
    private final PaymentService payments;
    private final DuesProvider duesProvider;
    private final Clock clock;
    private final Duration tolerance;

    public WebhookHandler(WebhookSignatureVerifier verifier, PaymentService payments,
                          DuesProvider duesProvider, Clock clock, Duration tolerance) {
        this.verifier = Objects.requireNonNull(verifier, "verifier must not be null");
        this.payments = Objects.requireNonNull(payments, "payments must not be null");
        this.duesProvider = Objects.requireNonNull(duesProvider, "duesProvider must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.tolerance = Objects.requireNonNull(tolerance, "tolerance must not be null");
    }

    /** @throws WebhookRejectedException if the message is forged, stale or malformed */
    public PaymentResult handle(WebhookPayload payload) {
        if (!verifier.verify(payload)) {
            throw new WebhookRejectedException("invalid signature");
        }

        long ageSeconds = Math.abs(clock.instant().getEpochSecond() - payload.timestampEpochSeconds());
        if (ageSeconds > tolerance.getSeconds()) {
            throw new WebhookRejectedException("message outside the allowed time window");
        }

        Money amount;
        try {
            amount = Money.ofMinor(payload.amountMinor(), Currency.getInstance(payload.currency()));
        } catch (IllegalArgumentException e) {
            throw new WebhookRejectedException("unknown currency: " + payload.currency());
        }
        if (!amount.isPositive()) {
            throw new WebhookRejectedException("amount must be positive");
        }

        PaymentCommand command = new PaymentCommand(
                payload.loanId(),
                "webhook:" + payload.eventId(),
                amount,
                LocalDateTime.ofInstant(Instant.ofEpochSecond(payload.timestampEpochSeconds()), ZoneOffset.UTC));
        return payments.process(command, duesProvider.duesFor(payload.loanId()));
    }
}
