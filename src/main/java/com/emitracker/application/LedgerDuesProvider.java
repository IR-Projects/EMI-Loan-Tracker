package com.emitracker.application;

import com.emitracker.domain.Loan;
import com.emitracker.domain.ledger.LedgerRepository;
import com.emitracker.domain.payment.Dues;
import com.emitracker.domain.payment.DuesProvider;
import com.emitracker.domain.repository.LoanRepository;
import com.emitracker.domain.repository.ScheduleRepository;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/** The real {@link DuesProvider}: what a loan owes right now, from its schedule and ledger. */
public class LedgerDuesProvider implements DuesProvider {

    private final LoanRepository loans;
    private final ScheduleRepository schedules;
    private final LedgerRepository ledger;
    private final Clock clock;

    public LedgerDuesProvider(LoanRepository loans, ScheduleRepository schedules,
                              LedgerRepository ledger, Clock clock) {
        this.loans = Objects.requireNonNull(loans);
        this.schedules = Objects.requireNonNull(schedules);
        this.ledger = Objects.requireNonNull(ledger);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public Dues duesFor(UUID loanId) {
        Loan loan = loans.findById(loanId)
                .orElseThrow(() -> new LoanNotFoundException("No such loan."));
        return LoanPosition.of(
                loan,
                schedules.findByLoanId(loanId)
                        .orElseThrow(() -> new IllegalStateException("Loan " + loanId + " has no schedule.")),
                ledger.findByLoanId(loanId),
                LocalDate.now(clock)).dues();
    }
}
