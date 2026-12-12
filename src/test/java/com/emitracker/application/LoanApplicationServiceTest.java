package com.emitracker.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.emitracker.domain.Loan;
import com.emitracker.domain.LoanFactory;
import com.emitracker.domain.LoanStatus;
import com.emitracker.domain.Money;
import com.emitracker.domain.event.InMemoryEventBus;
import com.emitracker.domain.ledger.InMemoryLedgerRepository;
import com.emitracker.domain.ledger.LedgerEntryType;
import com.emitracker.domain.payment.PaymentAllocator;
import com.emitracker.domain.payment.PaymentResult;
import com.emitracker.domain.payment.PaymentService;
import com.emitracker.domain.schedule.AmortizationEngine;

class LoanApplicationServiceTest {

    private static final Currency TRY = Currency.getInstance("TRY");

    private final UUID userId = UUID.randomUUID();
    private final TestClock clock = new TestClock(LocalDate.of(2026, 1, 15));
    private final InMemoryLoanRepository loans = new InMemoryLoanRepository();
    private final InMemoryScheduleRepository schedules = new InMemoryScheduleRepository();
    private final InMemoryLedgerRepository ledger = new InMemoryLedgerRepository();
    private final InMemoryEventBus bus = new InMemoryEventBus();
    private final LoanApplicationService service = new LoanApplicationService(
            loans, schedules, ledger, new LoanFactory(), new AmortizationEngine(),
            new PaymentService(ledger, new PaymentAllocator(), bus),
            new LoanStatusRefresher(loans, bus), clock);

    private Money m(long minor) {
        return Money.ofMinor(minor, TRY);
    }

    private Loan openLoan() {
        return openLoan(userId, "Car loan");
    }

    private Loan openLoan(UUID owner, String name) {
        return service.createLoan(new CreateLoanCommand(
                owner, name, "for the car", m(1_000_000), 1200, 12, 15, 5,
                LocalDate.of(2026, 1, 15), "Test Bank"));
    }

    @Test
    void createLoan_savesTheLoanItsScheduleAndTheDisbursement() {
        Loan loan = openLoan();

        assertEquals(LoanStatus.ACTIVE, loans.findById(loan.getId()).get().getStatus());
        assertEquals(12, schedules.findByLoanId(loan.getId()).get().size());
        var entries = ledger.findByLoanId(loan.getId());
        assertEquals(1, entries.size());
        assertEquals(LedgerEntryType.DISBURSEMENT, entries.get(0).type());
        assertEquals(m(1_000_000), entries.get(0).amount());
    }

    @Test
    void createLoan_rejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> service.createLoan(new CreateLoanCommand(
                userId, "Bad", null, m(1_000_000), 1200, 0, 15, 5, LocalDate.of(2026, 1, 15), "Bank")));
    }

    @Test
    void recordPayment_updatesWhatIsOwed() {
        Loan loan = openLoan();
        LoanDetails before = service.getDetails(userId, loan.getId());

        PaymentResult result = service.recordPayment(userId, loan.getId(), m(88_849), "pay-1");

        assertEquals(PaymentResult.Status.RECORDED, result.status());
        LoanDetails after = service.getDetails(userId, loan.getId());
        assertEquals(before.position().outstandingTotal().minus(m(88_849)), after.position().outstandingTotal());
        assertEquals(1, after.position().payments().size());
        assertEquals(List.of(1), after.position().paidInstallmentNumbers());
    }

    @Test
    void recordPayment_withTheSameKeyTwice_recordsOnlyOnce() {
        Loan loan = openLoan();

        service.recordPayment(userId, loan.getId(), m(88_849), "pay-1");
        PaymentResult second = service.recordPayment(userId, loan.getId(), m(88_849), "pay-1");

        assertEquals(PaymentResult.Status.DUPLICATE, second.status());
        assertEquals(1, service.getDetails(userId, loan.getId()).position().payments().size());
    }

    @Test
    void recordPayment_rejectsMoreThanIsOwed() {
        Loan loan = openLoan();
        Money tooMuch = service.getDetails(userId, loan.getId()).position().outstandingTotal().plus(m(1));

        assertThrows(IllegalArgumentException.class,
                () -> service.recordPayment(userId, loan.getId(), tooMuch, "pay-1"));
        assertTrue(service.getDetails(userId, loan.getId()).position().payments().isEmpty());
    }

    @Test
    void recordPayment_forSomeoneElsesLoan_isNotFound() {
        Loan loan = openLoan();

        assertThrows(LoanNotFoundException.class,
                () -> service.recordPayment(UUID.randomUUID(), loan.getId(), m(1_000), "pay-1"));
        assertThrows(LoanNotFoundException.class, () -> service.getDetails(UUID.randomUUID(), loan.getId()));
    }

    @Test
    void payingEverything_closesTheLoanAndBlocksFurtherPayments() {
        Loan loan = openLoan();
        Money everything = service.getDetails(userId, loan.getId()).position().outstandingTotal();

        service.recordPayment(userId, loan.getId(), everything, "pay-all");

        assertEquals(LoanStatus.CLOSED, loans.findById(loan.getId()).get().getStatus());
        assertEquals(LoanStatus.CLOSED, service.getDetails(userId, loan.getId()).status());
        assertThrows(IllegalStateException.class,
                () -> service.recordPayment(userId, loan.getId(), m(100), "pay-more"));
    }

    @Test
    void listLoans_showsTheNextDueInstallmentOfEachLoan() {
        Loan loan = openLoan();
        openLoan(UUID.randomUUID(), "Someone else's loan");

        List<LoanSummary> list = service.listLoans(userId);

        assertEquals(1, list.size());
        assertEquals(loan.getId(), list.get(0).id());
        assertEquals(LocalDate.of(2026, 2, 15), list.get(0).nextDueDate());
        assertEquals(m(88_849), list.get(0).nextDueAmount());
    }

    @Test
    void dashboard_showsUpcomingThenOverdueInstallments() {
        Loan loan = openLoan();

        clock.setDay(LocalDate.of(2026, 2, 10));
        Dashboard soon = service.dashboard(userId);
        assertEquals(1, soon.loanCount());
        assertEquals(1, soon.upcoming().size());
        assertEquals(5, soon.upcoming().get(0).daysUntilDue());
        assertTrue(soon.overdue().isEmpty());

        clock.setDay(LocalDate.of(2026, 2, 25));
        Dashboard late = service.dashboard(userId);
        assertEquals(1, late.overdue().size());
        assertEquals(loan.getId(), late.overdue().get(0).loanId());
        assertFalse(late.overdue().get(0).daysUntilDue() > 0);
    }

    @Test
    void getDetails_reportsOverdueWithoutWaitingForTheDailyScan() {
        Loan loan = openLoan();
        clock.setDay(LocalDate.of(2026, 2, 25));

        assertEquals(LoanStatus.OVERDUE, service.getDetails(userId, loan.getId()).status());
        assertEquals(LoanStatus.ACTIVE, loans.findById(loan.getId()).get().getStatus());
    }

    @Test
    void updateDetails_changesOnlyTheDescriptiveFields() {
        Loan loan = openLoan();

        service.updateDetails(userId, loan.getId(), "New name", "new description", "Other Bank");

        Loan stored = loans.findById(loan.getId()).get();
        assertEquals("New name", stored.getName());
        assertEquals("Other Bank", stored.getLenderName());
        assertEquals(loan.getPrincipal(), stored.getPrincipal());
        assertThrows(IllegalArgumentException.class,
                () -> service.updateDetails(userId, loan.getId(), " ", null, "Bank"));
    }

    @Test
    void deleteLoan_removesItButKeepsTheLedgerHistory() {
        Loan loan = openLoan();

        service.deleteLoan(userId, loan.getId());

        assertTrue(loans.findById(loan.getId()).isEmpty());
        assertFalse(ledger.findByLoanId(loan.getId()).isEmpty());
        assertThrows(LoanNotFoundException.class, () -> service.getDetails(userId, loan.getId()));
    }
}
