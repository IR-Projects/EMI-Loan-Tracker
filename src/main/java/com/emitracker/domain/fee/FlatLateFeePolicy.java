package com.emitracker.domain.fee;

import com.emitracker.domain.Money;

import java.util.Objects;

/** A fixed fee, charged once as soon as the grace period has ended. It does not grow. */
public final class FlatLateFeePolicy implements LateFeePolicy {

    private final Money fee;

    public FlatLateFeePolicy(Money fee) {
        this.fee = Objects.requireNonNull(fee, "fee must not be null");
        if (fee.isNegative()) {
            throw new IllegalArgumentException("fee must not be negative");
        }
    }

    @Override
    public Money totalFee(Money overdueAmount, int daysPastGrace) {
        Objects.requireNonNull(overdueAmount, "overdueAmount must not be null");
        if (daysPastGrace <= 0 || overdueAmount.isZero()) {
            return Money.zero(overdueAmount.currency());
        }
        return fee;
    }
}
