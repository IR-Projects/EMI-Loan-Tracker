package com.emitracker.domain.fee;

import com.emitracker.domain.Money;

import java.util.Objects;

/**
 * A fee that grows every day the installment stays late: {@code overdue x dailyRate x days}.
 * It is simple interest, not compounded, and may have a cap so one missed payment cannot grow
 * without limit.
 *
 * <p>Rate and days are multiplied <em>before</em> the single rounding step, so the total never
 * drifts by a minor unit per day.
 */
public final class DailyAccruingLateFeePolicy implements LateFeePolicy {

    private final long dailyRateBps;
    private final Money cap;

    /** Without a cap. */
    public DailyAccruingLateFeePolicy(long dailyRateBps) {
        this(dailyRateBps, null);
    }

    /** @param cap the most this policy will ever charge; {@code null} for no limit */
    public DailyAccruingLateFeePolicy(long dailyRateBps, Money cap) {
        if (dailyRateBps < 0) {
            throw new IllegalArgumentException("dailyRateBps must not be negative");
        }
        if (cap != null && cap.isNegative()) {
            throw new IllegalArgumentException("cap must not be negative");
        }
        this.dailyRateBps = dailyRateBps;
        this.cap = cap;
    }

    @Override
    public Money totalFee(Money overdueAmount, int daysPastGrace) {
        Objects.requireNonNull(overdueAmount, "overdueAmount must not be null");
        if (daysPastGrace <= 0 || overdueAmount.isZero()) {
            return Money.zero(overdueAmount.currency());
        }
        Money fee = overdueAmount.multiplyByBps(Math.multiplyExact(dailyRateBps, (long) daysPastGrace));
        if (cap != null && fee.compareTo(cap) > 0) {
            return cap;
        }
        return fee;
    }
}
