package com.emitracker.domain.fee;

import com.emitracker.domain.Money;

/**
 * Strategy for how much a late installment costs.
 *
 * <p>A policy answers one question: "what is the <em>total</em> fee owed so far?". It does not
 * know about ledgers or dates; callers turn the calendar into {@code daysPastGrace}. Asking for
 * the total (not the increment) is what makes accrual safe to repeat: the caller subtracts what
 * has already been charged.
 */
public interface LateFeePolicy {

    /**
     * @param overdueAmount the unpaid amount that is late (never negative)
     * @param daysPastGrace days since the grace period ended; 0 or less means not late yet
     * @return the total fee owed to date, never negative, in the currency of {@code overdueAmount}
     */
    Money totalFee(Money overdueAmount, int daysPastGrace);
}
