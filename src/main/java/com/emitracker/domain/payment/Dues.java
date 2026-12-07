package com.emitracker.domain.payment;

import com.emitracker.domain.Money;

import java.util.Objects;

/** What a borrower currently owes, split by kind. Payments clear these in that order. */
public record Dues(Money fees, Money interest, Money principal) {

    public Dues {
        Objects.requireNonNull(fees, "fees must not be null");
        Objects.requireNonNull(interest, "interest must not be null");
        Objects.requireNonNull(principal, "principal must not be null");
        if (fees.isNegative() || interest.isNegative() || principal.isNegative()) {
            throw new IllegalArgumentException("dues must not be negative");
        }
        if (!fees.currency().equals(interest.currency()) || !fees.currency().equals(principal.currency())) {
            throw new IllegalArgumentException("all dues must share one currency");
        }
    }

    public Money total() {
        return fees.plus(interest).plus(principal);
    }
}
