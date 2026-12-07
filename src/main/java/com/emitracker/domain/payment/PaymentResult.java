package com.emitracker.domain.payment;

import com.emitracker.domain.Money;

/**
 * Outcome of recording a payment.
 *
 * @param allocation how the payment was split; {@code null} when {@code status} is
 *                   {@link Status#DUPLICATE}, because nothing new was recorded
 */
public record PaymentResult(Status status, Money amount, Allocation allocation) {

    public enum Status {
        /** The payment was written to the ledger now. */
        RECORDED,
        /** A payment with this key already existed; nothing was written. */
        DUPLICATE
    }

    public boolean isDuplicate() {
        return status == Status.DUPLICATE;
    }
}
