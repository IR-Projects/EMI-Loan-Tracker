package com.emitracker.application;

import com.emitracker.application.LoanPosition.InstallmentView;
import com.emitracker.domain.Loan;
import com.emitracker.domain.LoanStatus;
import com.emitracker.domain.Money;
import com.emitracker.domain.fee.FeeAccrualService;
import com.emitracker.domain.fee.LateFeePolicy;
import com.emitracker.domain.ledger.LedgerRepository;
import com.emitracker.domain.repository.LoanRepository;
import com.emitracker.domain.repository.ScheduleRepository;
import com.emitracker.domain.schedule.Schedule;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The daily scan. For every open loan it charges the late fee of each overdue installment and
 * refreshes the loan's lifecycle status.
 *
 * <p>Safe to run twice on the same day: {@link FeeAccrualService} charges only what is not
 * charged yet, and the status is only saved (and announced) when it really changes. One broken
 * loan is reported in the result and never stops the others.
 */
public class DueDateScanner {

    private final LoanRepository loans;
    private final ScheduleRepository schedules;
    private final LedgerRepository ledger;
    private final FeeAccrualService fees;
    private final LateFeePolicy feePolicy;
    private final LoanStatusRefresher statusRefresher;

    public DueDateScanner(LoanRepository loans, ScheduleRepository schedules, LedgerRepository ledger,
                          FeeAccrualService fees, LateFeePolicy feePolicy, LoanStatusRefresher statusRefresher) {
        this.loans = Objects.requireNonNull(loans);
        this.schedules = Objects.requireNonNull(schedules);
        this.ledger = Objects.requireNonNull(ledger);
        this.fees = Objects.requireNonNull(fees);
        this.feePolicy = Objects.requireNonNull(feePolicy);
        this.statusRefresher = Objects.requireNonNull(statusRefresher);
    }

    public ScanReport scan(LocalDate today) {
        Objects.requireNonNull(today, "today must not be null");
        int checked = 0;
        int feesPosted = 0;
        int statusChanges = 0;
        List<String> errors = new ArrayList<>();

        for (Loan loan : loans.findAll()) {
            if (loan.getStatus() == LoanStatus.CLOSED) {
                continue;
            }
            checked++;
            try {
                Schedule schedule = schedules.findByLoanId(loan.getId())
                        .orElseThrow(() -> new IllegalStateException("no schedule"));
                LoanPosition position = LoanPosition.of(loan, schedule, ledger.findByLoanId(loan.getId()), today);

                for (InstallmentView late : position.overdueInstallments()) {
                    Money charged = fees.accrue(loan.getId(), late.number(), feePolicy,
                            late.remaining(), late.dueDate(), loan.getGracePeriodDays(), today);
                    if (charged.isPositive()) {
                        feesPosted++;
                    }
                }
                if (statusRefresher.refresh(loan, schedule, position, today)) {
                    statusChanges++;
                }
            } catch (RuntimeException e) {
                errors.add(loan.getId() + ": " + e.getMessage());
            }
        }
        return new ScanReport(checked, feesPosted, statusChanges, List.copyOf(errors));
    }
}
