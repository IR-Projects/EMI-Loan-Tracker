package com.emitracker.domain.payment;

import com.emitracker.domain.Money;

import java.util.Currency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

class PaymentAllocatorTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private final PaymentAllocator allocator = new PaymentAllocator();

    private static Money tl(long minor) {
        return Money.ofMinor(minor, TRY);
    }

    // owes: fees 500, interest 1 000, principal 9 000
    private final Dues dues = new Dues(tl(500), tl(1_000), tl(9_000));

    @Test
    void feesAreClearedFirst() {
        Allocation a = allocator.allocate(tl(300), dues);

        assertEquals(new Allocation(tl(300), tl(0), tl(0), tl(0)), a);
    }

    @Test
    void thenInterest() {
        Allocation a = allocator.allocate(tl(1_200), dues);

        assertEquals(new Allocation(tl(500), tl(700), tl(0), tl(0)), a);
    }

    @Test
    void thenPrincipal() {
        Allocation a = allocator.allocate(tl(5_000), dues);

        assertEquals(new Allocation(tl(500), tl(1_000), tl(3_500), tl(0)), a);
    }

    @Test
    void exactPayoff_leavesNoExcess() {
        Allocation a = allocator.allocate(tl(10_500), dues);

        assertEquals(new Allocation(tl(500), tl(1_000), tl(9_000), tl(0)), a);
    }

    @Test
    void overpayment_isReportedAsExcess_notLost() {
        Allocation a = allocator.allocate(tl(12_000), dues);

        assertEquals(tl(1_500), a.excess());
        assertEquals(tl(12_000), a.total());
    }

    @Test
    void nothingOwedForFees_skipsStraightToInterest() {
        Allocation a = allocator.allocate(tl(400), new Dues(tl(0), tl(1_000), tl(9_000)));

        assertEquals(new Allocation(tl(0), tl(400), tl(0), tl(0)), a);
    }

    @Test
    void allocationAlwaysAddsUpToThePayment() {
        for (long payment = 1; payment <= 12_000; payment += 37) {
            assertEquals(tl(payment), allocator.allocate(tl(payment), dues).total());
        }
    }

    @Test
    void rejectsNonPositivePayment() {
        assertThrows(IllegalArgumentException.class, () -> allocator.allocate(tl(0), dues));
        assertThrows(IllegalArgumentException.class, () -> allocator.allocate(tl(-5), dues));
    }

    @Test
    void rejectsCurrencyMismatch() {
        Money usd = Money.ofMinor(100, Currency.getInstance("USD"));

        assertThrows(IllegalArgumentException.class, () -> allocator.allocate(usd, dues));
    }

    @Test
    void duesRejectNegativeOrMixedCurrency() {
        assertThrows(IllegalArgumentException.class, () -> new Dues(tl(-1), tl(0), tl(0)));
        assertThrows(IllegalArgumentException.class,
                () -> new Dues(tl(0), Money.ofMinor(0, Currency.getInstance("USD")), tl(0)));
    }
}
