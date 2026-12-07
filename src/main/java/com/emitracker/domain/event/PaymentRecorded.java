package com.emitracker.domain.event;

import com.emitracker.domain.Money;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A payment was written to the ledger.
 *
 * @param feesPaid      part of the payment that cleared late fees
 * @param interestPaid  part that cleared interest
 * @param principalPaid part that reduced principal
 * @param excess        part left over after everything due was cleared (a possible prepayment)
 */
public record PaymentRecorded(
        UUID loanId,
        String idempotencyKey,
        Money amount,
        Money feesPaid,
        Money interestPaid,
        Money principalPaid,
        Money excess,
        LocalDateTime occurredAt) implements DomainEvent {
}
