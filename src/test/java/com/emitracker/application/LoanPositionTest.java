package com.emitracker.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.emitracker.application.LoanPosition.InstallmentStatus;
import com.emitracker.domain.Loan;
import com.emitracker.domain.LoanFactory;
import com.emitracker.domain.Money;
import com.emitracker.domain.ledger.LedgerEntry;
import com.emitracker.domain.ledger.LedgerEntryType;
import com.emitracker.domain.payment.Dues;
import com.emitracker.domain.schedule.AmortizationEngine;
import com.emitracker.domain.schedule.Schedule;

class LoanPositionTest {

    private static final Currency TRY = Currency.getInstance("TRY");

    // 10.000,00 TL, 12 months, 12%, due on the 15th, 5 days grace: every installment is 888,49 TL.
    private final Loan loan = new LoanFactory().createFixedRateLoan(
            UUID.randomUUID(), "Car", null, Money.ofMinor(1_000_000, TRY), 1200, 12, 15, 5,
            LocalDate.of(2026, 1, 15), "Test Bank");
    private final Schedule schedule = new AmortizationEngine().generate(loan);
    private final List<LedgerEntry> ledger = new ArrayList<>();

    private Money m(long minor) {
        return Money.ofMinor(minor, TRY);
    }

    private void add(LedgerEntryType type, long minor) {
        ledger.add(new LedgerEntry(UUID.randomUUID(), loan.getId(), type, m(minor),
                LocalDateTime.of(2026, 2, 1, 9, 0).plusMinutes(ledger.size()), "k" + ledger.size()));
    }

    private LoanPosition at(LocalDate day) {
        return LoanPosition.of(loan, schedule, ledger, day);
    }

    @Test
    void withoutPayments_futureInstallmentsAreWaiting() {
        LoanPosition position = at(LocalDate.of(2026, 2, 1));

        assertTrue(position.installments().stream().allMatch(v -> v.status() == InstallmentStatus.WAITING));
        assertEquals(1, position.nextUnpaid().get().number());
        assertEquals(schedule.totalPrincipal().plus(schedule.totalInterest()), position.outstandingTotal());
        assertEquals(m(1_000_000), position.remainingPrincipal());
    }

    @Test
    void aFullPaymentMarksTheFirstInstallmentPaid() {
        add(LedgerEntryType.PAYMENT, 88_849);

        LoanPosition position = at(LocalDate.of(2026, 2, 10));

        assertEquals(InstallmentStatus.PAID, position.installments().get(0).status());
        assertEquals(InstallmentStatus.WAITING, position.installments().get(1).status());
        assertEquals(List.of(1), position.paidInstallmentNumbers());
        assertEquals(2, position.nextUnpaid().get().number());
    }

    @Test
    void aPartialPaymentLeavesTheInstallmentOpenAndClearsInterestFirst() {
        add(LedgerEntryType.PAYMENT, 5_000);

        LoanPosition position = at(LocalDate.of(2026, 2, 1));

        var first = position.installments().get(0);
        assertTrue(first.isPartiallyPaid());
        assertEquals(m(5_000), first.paid());
        assertEquals(m(83_849), first.remaining());
        // interest 100,00 TL is cleared first, so 50,00 TL of it is still open
        Dues dues = position.dues();
        assertEquals(m(5_000), dues.interest());
        assertEquals(m(78_849), dues.principal());
        assertEquals(m(0), dues.fees());
    }

    @Test
    void lateFeesAreClearedBeforeInstallments() {
        add(LedgerEntryType.FEE_ACCRUAL, 2_000);
        add(LedgerEntryType.PAYMENT, 88_849);

        LoanPosition position = at(LocalDate.of(2026, 2, 10));

        assertEquals(m(0), position.feesOutstanding());
        assertEquals(m(86_849), position.installments().get(0).paid());
        assertEquals(m(2_000), position.installments().get(0).remaining());
    }

    @Test
    void feesStayOutstandingUntilPaid() {
        add(LedgerEntryType.FEE_ACCRUAL, 2_000);

        LoanPosition position = at(LocalDate.of(2026, 3, 1));

        assertEquals(m(2_000), position.feesOutstanding());
        assertEquals(m(2_000), position.dues().fees());
    }

    @Test
    void anInstallmentBecomesDueOnItsDateAndOverdueAfterTheGracePeriod() {
        assertEquals(InstallmentStatus.WAITING, at(LocalDate.of(2026, 2, 14)).installments().get(0).status());
        assertEquals(InstallmentStatus.DUE, at(LocalDate.of(2026, 2, 15)).installments().get(0).status());
        assertEquals(InstallmentStatus.DUE, at(LocalDate.of(2026, 2, 20)).installments().get(0).status());
        assertEquals(InstallmentStatus.OVERDUE, at(LocalDate.of(2026, 2, 21)).installments().get(0).status());
        assertEquals(1, at(LocalDate.of(2026, 2, 21)).overdueInstallments().size());
    }

    @Test
    void payingEverythingSettlesTheLoan() {
        LoanPosition before = at(LocalDate.of(2026, 2, 1));
        add(LedgerEntryType.PAYMENT, before.outstandingTotal().minorUnits());

        LoanPosition position = at(LocalDate.of(2026, 2, 1));

        assertTrue(position.isFullySettled());
        assertEquals(m(0), position.outstandingTotal());
        assertEquals(m(0), position.remainingPrincipal());
        assertTrue(position.nextUnpaid().isEmpty());
    }

    @Test
    void paymentsAreListedNewestFirst() {
        add(LedgerEntryType.PAYMENT, 1_000);
        add(LedgerEntryType.PAYMENT, 2_000);

        List<LoanPosition.PaymentView> payments = at(LocalDate.of(2026, 2, 1)).payments();

        assertEquals(m(2_000), payments.get(0).amount());
        assertEquals(m(1_000), payments.get(1).amount());
        assertFalse(payments.isEmpty());
    }
}
