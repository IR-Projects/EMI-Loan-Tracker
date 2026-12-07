package com.emitracker.domain.payment;

import com.emitracker.domain.Money;

import java.util.Objects;

/**
 * Decides which part of a payment clears what: late fees first, then interest, then principal.
 *
 * <p>This order is the usual lending convention. It means a partial payment never reduces the
 * principal while fees or interest are still unpaid, which keeps interest calculations honest.
 * A pure function: no state, no ledger, no dates.
 */
public final class PaymentAllocator {

    public Allocation allocate(Money payment, Dues dues) {
        Objects.requireNonNull(payment, "payment must not be null");
        Objects.requireNonNull(dues, "dues must not be null");
        if (!payment.isPositive()) {
            throw new IllegalArgumentException("payment must be positive");
        }
        if (!payment.currency().equals(dues.fees().currency())) {
            throw new IllegalArgumentException("payment and dues must share one currency");
        }

        Money remaining = payment;

        Money toFees = min(remaining, dues.fees());
        remaining = remaining.minus(toFees);

        Money toInterest = min(remaining, dues.interest());
        remaining = remaining.minus(toInterest);

        Money toPrincipal = min(remaining, dues.principal());
        remaining = remaining.minus(toPrincipal);

        return new Allocation(toFees, toInterest, toPrincipal, remaining);
    }

    private static Money min(Money a, Money b) {
        return a.compareTo(b) <= 0 ? a : b;
    }
}
