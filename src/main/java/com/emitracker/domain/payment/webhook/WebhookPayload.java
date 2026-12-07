package com.emitracker.domain.payment.webhook;

import java.util.UUID;

/**
 * What the payment provider sends us when a payment succeeds.
 *
 * @param eventId             the provider's unique id for this notification; becomes our idempotency key
 * @param timestampEpochSeconds when the provider sent it (used to reject old, replayed messages)
 * @param signature           hex HMAC-SHA256 over the other fields
 */
public record WebhookPayload(
        String eventId,
        UUID loanId,
        long amountMinor,
        String currency,
        long timestampEpochSeconds,
        String signature) {
}
