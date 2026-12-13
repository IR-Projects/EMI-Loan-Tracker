package com.emitracker.config;

import com.emitracker.application.CreateLoanCommand;
import com.emitracker.application.DueDateScanner;
import com.emitracker.application.LoanApplicationService;
import com.emitracker.domain.Money;
import com.emitracker.web.DemoUser;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Currency;
import java.util.UUID;

/** On first start, creates one loan that began three months ago, so it is already late. */
@Component
@ConditionalOnProperty(name = "emitracker.demo", havingValue = "true")
public class DemoDataLoader implements CommandLineRunner {

    private final LoanApplicationService loans;
    private final DueDateScanner scanner;
    private final DemoUser user;
    private final Clock clock;

    public DemoDataLoader(LoanApplicationService loans, DueDateScanner scanner, DemoUser user, Clock clock) {
        this.loans = loans;
        this.scanner = scanner;
        this.user = user;
        this.clock = clock;
    }

    @Override
    public void run(String... args) {
        seed();
    }

    /** Creates the demo loan if the demo user has none. Also used by the reset button. */
    public void seed() {
        UUID userId = user.id();
        if (!loans.listLoans(userId).isEmpty()) {
            return;
        }
        LocalDate today = LocalDate.now(clock);
        loans.createLoan(new CreateLoanCommand(
                userId, "Demo car loan", "Created on first start",
                Money.ofMinor(1_000_000, Currency.getInstance("TRY")),
                1200, 12, 15, 3, today.minusMonths(3), "Demo Bank"));
        scanner.scan(today);
    }
}
