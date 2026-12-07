package com.emitracker.domain.payment;

import com.emitracker.domain.Money;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * A request to record a payment that has been confirmed.
 *
 * @param idempotencyKey identifies this payment across retries; the same key means the same payment
 */
public record PaymentCommand(UUID loanId, String idempotencyKey, Money amount, LocalDateTime paidAt) {

    public PaymentCommand {
        Objects.requireNonNull(loanId, "loanId must not be null");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(paidAt, "paidAt must not be null");
        if (idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotencyKey must not be blank");
        }
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("amount must be positive");
        }
    }
}
