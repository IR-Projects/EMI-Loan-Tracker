package com.emitracker.domain.schedule;

import java.time.LocalDate;
import java.util.Currency;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

import com.emitracker.domain.Loan;
import com.emitracker.domain.LoanStatus;
import com.emitracker.domain.Money;
import com.emitracker.domain.RateType;
import com.emitracker.domain.rate.FixedRateStrategy;
import com.emitracker.domain.rate.FloatingRateStrategy;

class AmortizationEngineTest {

    private final AmortizationEngine engine = new AmortizationEngine();
    private final Currency TRY = Currency.getInstance("TRY");

    private Loan createLoan(long principalMinor, int tenureMonths, int bps, LocalDate startDate) {
        return createLoan(principalMinor, tenureMonths, bps, startDate, 15, RateType.FIXED);
    }

    private Loan createLoan(long principalMinor, int tenureMonths, int bps, LocalDate startDate,
                            int dueDayOfMonth, RateType rateType) {
        return new Loan(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Test Loan",
                null,
                Money.ofMinor(principalMinor, TRY),
                bps,
                tenureMonths,
                dueDayOfMonth,
                5, // gracePeriodDays
                startDate,
                "Test Bank",
                rateType,
                LoanStatus.ACTIVE
        );
    }

    private long total(Installment i) {
        return i.principal().minorUnits() + i.interest().minorUnits();
    }

    @Test
    void generate_zeroInterest_SplitsEqually() {
        // 1200 TL (120.000 kuruş), 12 ay, faizsiz
        Loan loan = createLoan(120_000, 12, 0, LocalDate.of(2026, 1, 1));

        Schedule schedule = engine.generate(loan);

        assertEquals(12, schedule.size());
        assertEquals(10_000, schedule.getInstallments().get(0).principal().minorUnits());
        assertEquals(0, schedule.getInstallments().get(0).interest().minorUnits());
        assertEquals(110_000, schedule.getInstallments().get(0).balanceAfter().minorUnits());
        assertEquals(loan.getPrincipal().minorUnits(), schedule.totalPrincipal().minorUnits());
    }

    @Test
    void generate_withInterest_LastInstallmentAbsorbsRemainder() {
        // 1000 TL (100.000 kuruş), 12 ay, yıllık %12 (aylık %1)
        Loan loan = createLoan(100_000, 12, 1200, LocalDate.of(2026, 1, 1));

        Schedule schedule = engine.generate(loan);

        assertEquals(12, schedule.size());
        // İlk iki taksidin toplamı aynı olmalı (sabit EMI)
        assertEquals(total(schedule.getInstallments().get(0)), total(schedule.getInstallments().get(1)));
        // Tüm anaparaların toplamı kredi tutarına tam eşit, son bakiye 0
        assertEquals(loan.getPrincipal().minorUnits(), schedule.totalPrincipal().minorUnits());
        assertEquals(0, schedule.getInstallments().get(11).balanceAfter().minorUnits());
    }

    @Test
    void generate_handCheckedLoan_matchesKnownEmi() {
        // 10.000,00 TL, %12, 12 ay: bilinen taksit 888,49 TL
        Loan loan = createLoan(1_000_000, 12, 1200, LocalDate.of(2026, 1, 1));

        Schedule schedule = engine.generate(loan);

        assertEquals(88_849, total(schedule.getInstallments().get(0)));
        assertEquals(1_000_000, schedule.totalPrincipal().minorUnits());
        assertEquals(0, schedule.getInstallments().get(11).balanceAfter().minorUnits());
    }

    @Test
    void generate_usesDueDayOfMonth_andClampsToMonthEnd() {
        // Vade günü 31: Şubat 28'e, Nisan 30'a çekilir
        Loan loan = createLoan(100_000, 3, 1200, LocalDate.of(2026, 1, 15), 31, RateType.FIXED);

        Schedule schedule = engine.generate(loan);

        assertEquals(LocalDate.of(2026, 2, 28), schedule.getInstallments().get(0).dueDate());
        assertEquals(LocalDate.of(2026, 3, 31), schedule.getInstallments().get(1).dueDate());
        assertEquals(LocalDate.of(2026, 4, 30), schedule.getInstallments().get(2).dueDate());
    }

    @Test
    void generate_leapYearFebruaryHasTwentyNineDays() {
        Loan loan = createLoan(100_000, 2, 1200, LocalDate.of(2028, 1, 10), 30, RateType.FIXED);

        Schedule schedule = engine.generate(loan);

        assertEquals(LocalDate.of(2028, 2, 29), schedule.getInstallments().get(0).dueDate());
        assertEquals(LocalDate.of(2028, 3, 30), schedule.getInstallments().get(1).dueDate());
    }

    @Test
    void generate_firstInstallmentIsInTheMonthAfterTheStartMonth() {
        // Başlangıç 20 Ocak, vade günü 5 -> ilk vade 5 Şubat
        Loan loan = createLoan(100_000, 2, 1200, LocalDate.of(2026, 1, 20), 5, RateType.FIXED);

        Schedule schedule = engine.generate(loan);

        assertEquals(LocalDate.of(2026, 2, 5), schedule.getInstallments().get(0).dueDate());
        assertEquals(LocalDate.of(2026, 3, 5), schedule.getInstallments().get(1).dueDate());
    }

    @Test
    void generate_withoutStrategy_usesTheLoansOwnRate() {
        Loan loan = createLoan(1_000_000, 12, 1200, LocalDate.of(2026, 1, 1));

        assertEquals(
                engine.generate(loan, new FixedRateStrategy(1200)).getInstallments(),
                engine.generate(loan).getInstallments());
    }

    @Test
    void generate_floatingLoanWithStrategy_hasInterest() {
        // Değişken faizli kredi 0 bps ile oluşturulur; oran stratejiden gelmeli
        Loan loan = createLoan(1_000_000, 12, 0, LocalDate.of(2026, 1, 1), 15, RateType.FLOATING);
        FloatingRateStrategy rates = new FloatingRateStrategy(Map.of(LocalDate.of(2026, 1, 1), 1200));

        Schedule schedule = engine.generate(loan, rates);

        assertTrue(schedule.getInstallments().get(0).interest().minorUnits() > 0);
        assertEquals(10_000, schedule.getInstallments().get(0).interest().minorUnits());
        assertEquals(1_000_000, schedule.totalPrincipal().minorUnits());
    }

    @Test
    void generate_floatingRateChange_recomputesEmiFromThatInstallment() {
        Loan loan = createLoan(1_000_000, 12, 0, LocalDate.of(2026, 1, 1), 15, RateType.FLOATING);
        FloatingRateStrategy rates = new FloatingRateStrategy(Map.of(
                LocalDate.of(2026, 1, 1), 1200,
                LocalDate.of(2026, 7, 1), 1800));

        Schedule schedule = engine.generate(loan, rates);

        // 5. taksit 15 Haziran (%12), 6. taksit 15 Temmuz (%18)
        long fifth = total(schedule.getInstallments().get(4));
        long sixth = total(schedule.getInstallments().get(5));
        long seventh = total(schedule.getInstallments().get(6));
        assertTrue(sixth > fifth, "EMI should rise when the rate rises");
        assertEquals(sixth, seventh);
        assertEquals(1_000_000, schedule.totalPrincipal().minorUnits());
        assertEquals(0, schedule.getInstallments().get(11).balanceAfter().minorUnits());
    }

    @Test
    void generate_neverProducesNegativeBalances() {
        Loan loan = createLoan(1_000, 36, 3600, LocalDate.of(2026, 1, 31), 31, RateType.FIXED);

        Schedule schedule = engine.generate(loan);

        for (Installment i : schedule.getInstallments()) {
            assertTrue(i.balanceAfter().minorUnits() >= 0);
            assertTrue(i.principal().minorUnits() >= 0);
        }
        assertEquals(1_000, schedule.totalPrincipal().minorUnits());
    }

    @Test
    void regenerate_withPrepayment_PreservesPaidAndRecalculatesRemaining() {
        Loan loan = createLoan(120_000, 12, 0, LocalDate.of(2026, 1, 1));
        Schedule originalSchedule = engine.generate(loan);

        int paidCount = 3;
        Money prepayment = Money.ofMinor(30_000, TRY);

        Schedule newSchedule = engine.regenerate(loan, originalSchedule, paidCount, prepayment, loan.getInterestRateBps());

        assertEquals(12, newSchedule.size());
        assertEquals(originalSchedule.getInstallments().get(0), newSchedule.getInstallments().get(0));
        assertEquals(originalSchedule.getInstallments().get(2), newSchedule.getInstallments().get(2));

        // Kalan anapara 60.000, 9 aya bölünür: 6666 (son taksit artığı alır)
        assertEquals(6666, newSchedule.getInstallments().get(3).principal().minorUnits());
        assertEquals(90_000, newSchedule.totalPrincipal().minorUnits());
        assertEquals(0, newSchedule.getInstallments().get(11).balanceAfter().minorUnits());
    }

    @Test
    void regenerate_withRateChange_keepsPaidInstallmentsAndRaisesTheRest() {
        Loan loan = createLoan(1_000_000, 12, 1200, LocalDate.of(2026, 1, 1));
        Schedule original = engine.generate(loan);

        Schedule changed = engine.regenerate(loan, original, 3, Money.zero(TRY), 2400);

        assertEquals(original.getInstallments().get(2), changed.getInstallments().get(2));
        assertTrue(total(changed.getInstallments().get(3)) > total(original.getInstallments().get(3)));
        assertEquals(0, changed.getInstallments().get(11).balanceAfter().minorUnits());
        // Vade tarihleri değişmemeli
        for (int i = 0; i < 12; i++) {
            assertEquals(original.getInstallments().get(i).dueDate(), changed.getInstallments().get(i).dueDate());
        }
    }

    @Test
    void regenerate_throwsExceptionIfPrepaymentExceedsRemainingPrincipal() {
        Loan loan = createLoan(120_000, 12, 0, LocalDate.of(2026, 1, 1));
        Schedule originalSchedule = engine.generate(loan);
        Money excessivePrepayment = Money.ofMinor(100_000, TRY);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                engine.regenerate(loan, originalSchedule, 3, excessivePrepayment, loan.getInterestRateBps()));
        assertNotNull(ex);
    }

    @Test
    void regenerate_returnsOriginalScheduleIfFullyPaid() {
        Loan loan = createLoan(120_000, 12, 0, LocalDate.of(2026, 1, 1));
        Schedule originalSchedule = engine.generate(loan);

        Schedule newSchedule = engine.regenerate(loan, originalSchedule, 12, Money.zero(TRY), loan.getInterestRateBps());

        assertEquals(originalSchedule, newSchedule);
    }
}