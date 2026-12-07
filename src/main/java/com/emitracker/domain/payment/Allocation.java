package com.emitracker.domain.payment;

import com.emitracker.domain.Money;

/**
 * How one payment was split. {@code excess} is whatever remained after fees, interest and
 * principal were all cleared (a possible prepayment). The four parts always add up to the
 * payment.
 */
public record Allocation(Money fees, Money interest, Money principal, Money excess) {

    public Money total() {
        return fees.plus(interest).plus(principal).plus(excess);
    }
}
