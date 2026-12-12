package com.emitracker.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Currency;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.emitracker.domain.Loan;
import com.emitracker.domain.LoanFactory;
import com.emitracker.domain.LoanStatus;
import com.emitracker.domain.Money;
import com.emitracker.domain.event.InMemoryEventBus;
import com.emitracker.domain.fee.DailyAccruingLateFeePolicy;
import com.emitracker.domain.fee.FeeAccrualService;
import com.emitracker.domain.ledger.InMemoryLedgerRepository;
import com.emitracker.domain.ledger.LedgerEntry;
import com.emitracker.domain.ledger.LedgerEntryType;
import com.emitracker.domain.payment.PaymentAllocator;
import com.emitracker.domain.payment.PaymentService;
import com.emitracker.domain.schedule.AmortizationEngine;

class DueDateScannerTest {

    private static final Currency TRY = Currency.getInstance("TRY");

    private final UUID userId = UUID.randomUUID();
    private final TestClock clock = new TestClock(LocalDate.of(2026, 1, 15));
    private final InMemoryLoanRepository loans = new InMemoryLoanRepository();
    private final InMemoryScheduleRepository schedules = new InMemoryScheduleRepository();
    private final InMemoryLedgerRepository ledger = new InMemoryLedgerRepository();
    private final InMemoryEventBus bus = new InMemoryEventBus();
    private final LoanStatusRefresher refresher = new LoanStatusRefresher(loans, bus);
    private final LoanApplicationService service = new LoanApplicationService(
            loans, schedules, ledger, new LoanFactory(), new AmortizationEngine(),
            new PaymentService(ledger, new PaymentAllocator(), bus), refresher, clock);
    // 0,10% of the overdue amount for every day past the grace period
    private final DueDateScanner scanner = new DueDateScanner(
            loans, schedules, ledger, new FeeAccrualService(ledger, bus),
            new DailyAccruingLateFeePolicy(10), refresher);

    private Money m(long minor) {
        return Money.ofMinor(minor, TRY);
    }

    // First installment: 888,49 TL due 15 Feb 2026, grace period 5 days, so it is overdue from 21 Feb.
    private Loan openLoan() {
        return service.createLoan(new CreateLoanCommand(
                userId, "Car loan", null, m(1_000_000), 1200, 12, 15, 5,
                LocalDate.of(2026, 1, 15), "Test Bank"));
    }

    private long feesOf(Loan loan) {
        return ledger.findByLoanId(loan.getId()).stream()
                .filter(e -> e.type() == LedgerEntryType.FEE_ACCRUAL)
                .mapToLong(e -> e.amount().minorUnits())
                .sum();
    }

    @Test
    void anOnTimeLoanIsLeftAlone() {
        Loan loan = openLoan();

        ScanReport report = scanner.scan(LocalDate.of(2026, 2, 1));

        assertEquals(1, report.loansChecked());
        assertEquals(0, report.feesPosted());
        assertEquals(0, report.statusChanges());
        assertEquals(LoanStatus.ACTIVE, loans.findById(loan.getId()).get().getStatus());
    }

    @Test
    void aLoanBecomesDueOnItsDateWithoutAFee() {
        Loan loan = openLoan();

        ScanReport report = scanner.scan(LocalDate.of(2026, 2, 16));

        assertEquals(1, report.statusChanges());
        assertEquals(0, report.feesPosted());
        assertEquals(LoanStatus.DUE, loans.findById(loan.getId()).get().getStatus());
    }

    @Test
    void anOverdueLoanGetsAFeeAndTheOverdueStatus() {
        Loan loan = openLoan();

        ScanReport report = scanner.scan(LocalDate.of(2026, 2, 25));

        // 5 days past the grace period (20 Feb): 888,49 TL x 0,10% x 5 = 4,44 TL
        assertEquals(1, report.feesPosted());
        assertEquals(1, report.statusChanges());
        assertEquals(444, feesOf(loan));
        assertEquals(LoanStatus.OVERDUE, loans.findById(loan.getId()).get().getStatus());
    }

    @Test
    void runningTheScanTwiceOnTheSameDayChangesNothing() {
        Loan loan = openLoan();
        scanner.scan(LocalDate.of(2026, 2, 25));

        ScanReport second = scanner.scan(LocalDate.of(2026, 2, 25));

        assertEquals(0, second.feesPosted());
        assertEquals(0, second.statusChanges());
        assertEquals(444, feesOf(loan));
        assertEquals(1, ledger.findByLoanId(loan.getId()).stream()
                .filter(e -> e.type() == LedgerEntryType.FEE_ACCRUAL).count());
    }

    @Test
    void thenextDayChargesOnlyTheDifference() {
        Loan loan = openLoan();
        scanner.scan(LocalDate.of(2026, 2, 25));

        ScanReport next = scanner.scan(LocalDate.of(2026, 2, 26));

        assertEquals(1, next.feesPosted());
        assertEquals(533, feesOf(loan)); // 6 days: 888,49 TL x 0,10% x 6 = 5,33 TL in total
    }

    @Test
    void aLoanBecomesDelinquentAfterThirtyDays() {
        Loan loan = openLoan();

        scanner.scan(LocalDate.of(2026, 3, 20));

        assertEquals(LoanStatus.DELINQUENT, loans.findById(loan.getId()).get().getStatus());
    }

    @Test
    void payingWhatIsOwedLaterBringsTheLoanBackOnTrack() {
        Loan loan = openLoan();
        clock.setDay(LocalDate.of(2026, 2, 25));
        scanner.scan(LocalDate.of(2026, 2, 25));

        // the installment (888,49 TL) plus the fee (4,44 TL)
        service.recordPayment(userId, loan.getId(), m(88_849 + 444), "late-pay");

        assertEquals(LoanStatus.ACTIVE, loans.findById(loan.getId()).get().getStatus());
        assertEquals(0, scanner.scan(LocalDate.of(2026, 2, 25)).feesPosted());
    }

    @Test
    void closedLoansAreSkipped() {
        Loan loan = openLoan();
        loans.updateStatus(loan.getId(), LoanStatus.CLOSED);

        assertEquals(0, scanner.scan(LocalDate.of(2026, 6, 1)).loansChecked());
    }

    @Test
    void oneBrokenLoanDoesNotStopTheOthers() {
        Loan good = openLoan();
        // a loan with no schedule is broken
        Loan broken = new LoanFactory().createFixedRateLoan(
                userId, "Broken", null, m(500_000), 1200, 6, 15, 5, LocalDate.of(2026, 1, 15), "Bank");
        loans.save(broken);

        ScanReport report = scanner.scan(LocalDate.of(2026, 2, 25));

        assertEquals(2, report.loansChecked());
        assertEquals(1, report.failures());
        assertTrue(report.errors().get(0).contains(broken.getId().toString()));
        assertEquals(444, feesOf(good));
        assertEquals(LoanStatus.OVERDUE, loans.findById(good.getId()).get().getStatus());
    }
}
