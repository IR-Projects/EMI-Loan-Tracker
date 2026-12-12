package com.emitracker.application;

import com.emitracker.domain.Loan;
import com.emitracker.domain.LoanStatus;
import com.emitracker.domain.event.EventPublisher;
import com.emitracker.domain.event.LoanStateChanged;
import com.emitracker.domain.loan.ScheduleLoanContext;
import com.emitracker.domain.repository.LoanRepository;
import com.emitracker.domain.schedule.Schedule;

import java.time.LocalDate;
import java.util.Locale;
import java.util.Objects;

/**
 * Works out which lifecycle state a loan is in on a given day by replaying the State machine
 * over its schedule, and saves it (announcing the change once) when it differs from what is stored.
 */
public class LoanStatusRefresher {

    /** Days past the due date at which an unpaid loan becomes Delinquent. */
    static final int DELINQUENCY_THRESHOLD_DAYS = 30;

    private final LoanRepository loans;
    private final EventPublisher events;

    public LoanStatusRefresher(LoanRepository loans, EventPublisher events) {
        this.loans = Objects.requireNonNull(loans, "loans must not be null");
        this.events = Objects.requireNonNull(events, "events must not be null");
    }

    /** The state the loan is in on {@code today}, without saving anything. */
    public LoanStatus evaluate(Loan loan, Schedule schedule, LoanPosition position, LocalDate today) {
        int threshold = Math.max(DELINQUENCY_THRESHOLD_DAYS, loan.getGracePeriodDays());
        ScheduleLoanContext context = new ScheduleLoanContext(
                schedule, loan.getGracePeriodDays(), threshold, loan.getStartDate());
        for (int number : position.paidInstallmentNumbers()) {
            context.payInstallment(number);
        }
        LocalDate day = today.isBefore(loan.getStartDate()) ? loan.getStartDate() : today;
        context.advanceTo(day);
        return context.getState().status();
    }

    /** @return true if the stored status changed */
    public boolean refresh(Loan loan, Schedule schedule, LoanPosition position, LocalDate today) {
        LoanStatus newStatus = evaluate(loan, schedule, position, today);
        if (newStatus == loan.getStatus()) {
            return false;
        }
        loans.updateStatus(loan.getId(), newStatus);
        events.publish(new LoanStateChanged(
                loan.getId(), "STATUS_REFRESH", label(loan.getStatus()), label(newStatus), today));
        return true;
    }

    /** {@code OVERDUE} becomes {@code Overdue}, matching the names the notifications expect. */
    private static String label(LoanStatus status) {
        String lower = status.name().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
