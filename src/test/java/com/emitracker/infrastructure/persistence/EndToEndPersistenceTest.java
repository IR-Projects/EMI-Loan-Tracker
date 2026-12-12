package com.emitracker.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Currency;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.emitracker.application.CreateLoanCommand;
import com.emitracker.application.DueDateScanner;
import com.emitracker.application.LoanApplicationService;
import com.emitracker.application.LoanDetails;
import com.emitracker.application.ScanReport;
import com.emitracker.domain.Loan;
import com.emitracker.domain.LoanStatus;
import com.emitracker.domain.Money;
import com.emitracker.domain.ledger.LedgerEntryType;
import com.emitracker.domain.ledger.LedgerRepository;
import com.emitracker.domain.payment.PaymentResult;
import com.emitracker.domain.repository.LoanRepository;
import com.emitracker.domain.repository.ScheduleRepository;
import com.emitracker.domain.repository.User;
import com.emitracker.domain.repository.UserRepository;

/**
 * Runs the whole flow against the real PostgreSQL: open a loan, read it back, pay it (twice with
 * the same key), and let the daily scan charge a late fee. It checks the SQL, the schema and the
 * Spring wiring together.
 *
 * Needs the database from the README (Docker) and is switched on with EMI_DB_TESTS=true.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "EMI_DB_TESTS", matches = "true")
class EndToEndPersistenceTest {

    private static final Currency TRY = Currency.getInstance("TRY");

    @Autowired private UserRepository users;
    @Autowired private LoanRepository loans;
    @Autowired private ScheduleRepository schedules;
    @Autowired private LedgerRepository ledger;
    @Autowired private LoanApplicationService service;
    @Autowired private DueDateScanner scanner;

    private Money m(long minor) {
        return Money.ofMinor(minor, TRY);
    }

    @Test
    void openPayAndScan_workAgainstTheRealDatabase() {
        UUID userId = UUID.randomUUID();
        users.save(new User(userId, "e2e-" + userId + "@example.com", "E2E User", "not-a-real-hash"));
        assertTrue(users.findByEmail("E2E-" + userId + "@EXAMPLE.com").isPresent());

        // 10.000,00 TL, 12 months, 12%, due on the 15th, 5 days grace
        Loan loan = service.createLoan(new CreateLoanCommand(
                userId, "E2E loan", "created by the test", m(1_000_000), 1200, 12, 15, 5,
                LocalDate.of(2026, 1, 15), "Test Bank"));

        // saved and read back
        Loan stored = loans.findById(loan.getId()).orElseThrow();
        assertEquals("E2E loan", stored.getName());
        assertEquals(m(1_000_000), stored.getPrincipal());
        assertEquals(12, schedules.findByLoanId(loan.getId()).orElseThrow().size());
        assertEquals(1, ledger.findByLoanId(loan.getId()).size());
        assertEquals(1, loans.findByUserId(userId).size());

        LoanDetails details = service.getDetails(userId, loan.getId());
        assertEquals(12, details.position().installments().size());

        // paying twice with the same key records once
        PaymentResult first = service.recordPayment(userId, loan.getId(), m(88_849), "e2e-" + userId);
        PaymentResult second = service.recordPayment(userId, loan.getId(), m(88_849), "e2e-" + userId);
        assertEquals(PaymentResult.Status.RECORDED, first.status());
        assertEquals(PaymentResult.Status.DUPLICATE, second.status());
        assertEquals(1, service.getDetails(userId, loan.getId()).position().payments().size());

        // 25 March 2026: installment 2 (due 15 March, grace until 20 March) is 5 days late
        ScanReport report = scanner.scan(LocalDate.of(2026, 3, 25));
        assertEquals(0, report.failures(), () -> "scan errors: " + report.errors());
        long fees = ledger.findByLoanId(loan.getId()).stream()
                .filter(e -> e.type() == LedgerEntryType.FEE_ACCRUAL)
                .mapToLong(e -> e.amount().minorUnits())
                .sum();
        assertEquals(444, fees);
        assertEquals(LoanStatus.OVERDUE, loans.findById(loan.getId()).orElseThrow().getStatus());

        // deleting removes the loan and its schedule but keeps the ledger history
        service.deleteLoan(userId, loan.getId());
        assertTrue(loans.findById(loan.getId()).isEmpty());
        assertTrue(schedules.findByLoanId(loan.getId()).isEmpty());
        assertFalse(ledger.findByLoanId(loan.getId()).isEmpty());
    }
}
