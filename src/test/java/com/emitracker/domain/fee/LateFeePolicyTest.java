package com.emitracker.domain.fee;

import com.emitracker.domain.Money;

import java.util.Currency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

class LateFeePolicyTest {

    private static final Currency TRY = Currency.getInstance("TRY");

    private static Money tl(long minor) {
        return Money.ofMinor(minor, TRY);
    }

    // ---- flat ----

    @Test
    void flat_isZeroWhileStillInGrace() {
        LateFeePolicy policy = new FlatLateFeePolicy(tl(5_000));

        assertEquals(tl(0), policy.totalFee(tl(100_000), 0));
        assertEquals(tl(0), policy.totalFee(tl(100_000), -3));
    }

    @Test
    void flat_chargesTheFixedFee_andDoesNotGrow() {
        LateFeePolicy policy = new FlatLateFeePolicy(tl(5_000));

        assertEquals(tl(5_000), policy.totalFee(tl(100_000), 1));
        assertEquals(tl(5_000), policy.totalFee(tl(100_000), 90));
    }

    @Test
    void flat_chargesNothingWhenNothingIsOverdue() {
        assertEquals(tl(0), new FlatLateFeePolicy(tl(5_000)).totalFee(tl(0), 10));
    }

    @Test
    void flat_rejectsNegativeFee() {
        assertThrows(IllegalArgumentException.class, () -> new FlatLateFeePolicy(tl(-1)));
    }

    // ---- daily accruing ----

    @Test
    void daily_isZeroWhileStillInGrace() {
        assertEquals(tl(0), new DailyAccruingLateFeePolicy(10).totalFee(tl(100_000), 0));
    }

    @Test
    void daily_growsWithEachDay() {
        // 10 bps = 0.1% per day of 100 000 minor units = 100 per day
        LateFeePolicy policy = new DailyAccruingLateFeePolicy(10);

        assertEquals(tl(100), policy.totalFee(tl(100_000), 1));
        assertEquals(tl(300), policy.totalFee(tl(100_000), 3));
        assertEquals(tl(3_000), policy.totalFee(tl(100_000), 30));
    }

    @Test
    void daily_roundsOnceAtTheEnd_notOncePerDay() {
        // 1 bps of 5 000 = 0.5 per day. Rounding each day would give 3 days x 1 = 3 (or 0);
        // rounding the total gives 1.5 -> 2.
        assertEquals(tl(2), new DailyAccruingLateFeePolicy(1).totalFee(tl(5_000), 3));
    }

    @Test
    void daily_neverExceedsTheCap() {
        LateFeePolicy policy = new DailyAccruingLateFeePolicy(10, tl(1_000));

        assertEquals(tl(900), policy.totalFee(tl(100_000), 9));
        assertEquals(tl(1_000), policy.totalFee(tl(100_000), 10));
        assertEquals(tl(1_000), policy.totalFee(tl(100_000), 365));
    }

    @Test
    void daily_rejectsNegativeRateOrCap() {
        assertThrows(IllegalArgumentException.class, () -> new DailyAccruingLateFeePolicy(-1));
        assertThrows(IllegalArgumentException.class, () -> new DailyAccruingLateFeePolicy(10, tl(-1)));
    }
}
