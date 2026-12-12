package com.emitracker.application;

import com.emitracker.application.Dashboard.DueItem;
import com.emitracker.application.LoanPosition.InstallmentStatus;
import com.emitracker.application.LoanPosition.InstallmentView;
import com.emitracker.domain.Loan;
import com.emitracker.domain.LoanFactory;
import com.emitracker.domain.Money;
import com.emitracker.domain.ledger.LedgerEntry;
import com.emitracker.domain.ledger.LedgerEntryType;
import com.emitracker.domain.ledger.LedgerRepository;
import com.emitracker.domain.ledger.LedgerWriter;
import com.emitracker.domain.payment.PaymentCommand;
import com.emitracker.domain.payment.PaymentResult;
import com.emitracker.domain.payment.PaymentService;
import com.emitracker.domain.repository.LoanRepository;
import com.emitracker.domain.repository.ScheduleRepository;
import com.emitracker.domain.schedule.AmortizationEngine;
import com.emitracker.domain.schedule.Schedule;

import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The use cases of the application: open a loan, look at loans, record a payment, edit, delete.
 * It only coordinates; money rules live in the domain and the numbers on screen come from
 * {@link LoanPosition}.
 */
@Transactional
public class LoanApplicationService {

    private static final int UPCOMING_DAYS = 7;

    private final LoanRepository loans;
    private final ScheduleRepository schedules;
    private final LedgerRepository ledger;
    private final LoanFactory factory;
    private final AmortizationEngine engine;
    private final PaymentService payments;
    private final LoanStatusRefresher statusRefresher;
    private final Clock clock;

    public LoanApplicationService(LoanRepository loans, ScheduleRepository schedules, LedgerRepository ledger,
                                  LoanFactory factory, AmortizationEngine engine, PaymentService payments,
                                  LoanStatusRefresher statusRefresher, Clock clock) {
        this.loans = Objects.requireNonNull(loans);
        this.schedules = Objects.requireNonNull(schedules);
        this.ledger = Objects.requireNonNull(ledger);
        this.factory = Objects.requireNonNull(factory);
        this.engine = Objects.requireNonNull(engine);
        this.payments = Objects.requireNonNull(payments);
        this.statusRefresher = Objects.requireNonNull(statusRefresher);
        this.clock = Objects.requireNonNull(clock);
    }

    // ---------------------------------------------------------------- commands

    /** Opens a fixed-rate loan: saves it, generates and saves its schedule, and records the disbursement. */
    public Loan createLoan(CreateLoanCommand c) {
        Objects.requireNonNull(c, "command must not be null");
        Loan loan = factory.createFixedRateLoan(
                c.userId(), c.name(), c.description(), c.principal(), c.annualRateBps(),
                c.tenureMonths(), c.dueDayOfMonth(), c.gracePeriodDays(), c.startDate(), c.lenderName());
        Schedule schedule = engine.generate(loan);

        loans.save(loan);
        schedules.save(schedule);
        LedgerWriter.appendIfAbsent(ledger, new LedgerEntry(
                UUID.randomUUID(), loan.getId(), LedgerEntryType.DISBURSEMENT,
                loan.getPrincipal(), LocalDateTime.now(clock), "disbursement:" + loan.getId()));
        return loan;
    }

    /**
     * Records a payment made by the loan's owner.
     *
     * @param idempotencyKey one per form submission; sending the same key again records nothing new
     */
    public PaymentResult recordPayment(UUID userId, UUID loanId, Money amount, String idempotencyKey) {
        Objects.requireNonNull(amount, "amount must not be null");
        Loan loan = ownedLoan(userId, loanId);
        Schedule schedule = scheduleOf(loan);
        LocalDate today = today();

        LoanPosition before = positionOf(loan, schedule, today);
        if (!before.outstandingTotal().isPositive()) {
            throw new IllegalStateException("This loan has nothing left to pay.");
        }
        if (amount.compareTo(before.outstandingTotal()) > 0) {
            throw new IllegalArgumentException(
                    "The payment is more than the amount owed (" + before.outstandingTotal() + ").");
        }

        PaymentResult result = payments.process(
                new PaymentCommand(loanId, idempotencyKey, amount, LocalDateTime.now(clock)),
                before.dues());

        LoanPosition after = positionOf(loan, schedule, today);
        statusRefresher.refresh(loan, schedule, after, today);
        return result;
    }

    /** Only the descriptive fields can change; the money terms are fixed by the schedule. */
    public void updateDetails(UUID userId, UUID loanId, String name, String description, String lenderName) {
        ownedLoan(userId, loanId);
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("The loan needs a name.");
        }
        if (lenderName == null || lenderName.isBlank()) {
            throw new IllegalArgumentException("The loan needs a lender.");
        }
        loans.updateDetails(loanId, name.trim(), description, lenderName.trim());
    }

    /** Deletes the loan and its schedule; its ledger entries stay as history. */
    public void deleteLoan(UUID userId, UUID loanId) {
        ownedLoan(userId, loanId);
        loans.delete(loanId);
    }

    // ----------------------------------------------------------------- queries

    @Transactional(readOnly = true)
    public LoanDetails getDetails(UUID userId, UUID loanId) {
        Loan loan = ownedLoan(userId, loanId);
        Schedule schedule = scheduleOf(loan);
        LocalDate today = today();
        LoanPosition position = positionOf(loan, schedule, today);
        return new LoanDetails(loan, statusRefresher.evaluate(loan, schedule, position, today), position);
    }

    @Transactional(readOnly = true)
    public List<LoanSummary> listLoans(UUID userId) {
        LocalDate today = today();
        List<LoanSummary> result = new ArrayList<>();
        for (Loan loan : loans.findByUserId(userId)) {
            Schedule schedule = scheduleOf(loan);
            LoanPosition position = positionOf(loan, schedule, today);
            InstallmentView next = position.nextUnpaid().orElse(null);
            result.add(new LoanSummary(
                    loan.getId(), loan.getName(), loan.getLenderName(),
                    statusRefresher.evaluate(loan, schedule, position, today),
                    next == null ? null : next.dueDate(),
                    next == null ? null : next.remaining(),
                    position.outstandingTotal()));
        }
        result.sort(Comparator.comparing(LoanSummary::nextDueDate, Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    @Transactional(readOnly = true)
    public Dashboard dashboard(UUID userId) {
        LocalDate today = today();
        List<Loan> userLoans = loans.findByUserId(userId);
        List<DueItem> upcoming = new ArrayList<>();
        List<DueItem> overdue = new ArrayList<>();

        for (Loan loan : userLoans) {
            LoanPosition position = positionOf(loan, scheduleOf(loan), today);
            for (InstallmentView view : position.installments()) {
                long days = ChronoUnit.DAYS.between(today, view.dueDate());
                DueItem item = new DueItem(loan.getId(), loan.getName(), view.number(),
                        view.dueDate(), view.remaining(), days);
                if (view.status() == InstallmentStatus.OVERDUE) {
                    overdue.add(item);
                } else if ((view.status() == InstallmentStatus.DUE || view.status() == InstallmentStatus.WAITING)
                        && days <= UPCOMING_DAYS) {
                    upcoming.add(item);
                }
            }
        }
        upcoming.sort(Comparator.comparing(DueItem::dueDate));
        overdue.sort(Comparator.comparing(DueItem::dueDate));
        return new Dashboard(userLoans.size(), upcoming, overdue);
    }

    // ----------------------------------------------------------------- helpers

    private Loan ownedLoan(UUID userId, UUID loanId) {
        return loans.findById(loanId)
                .filter(l -> l.getUserId().equals(userId))
                .orElseThrow(() -> new LoanNotFoundException("No such loan."));
    }

    private Schedule scheduleOf(Loan loan) {
        return schedules.findByLoanId(loan.getId())
                .orElseThrow(() -> new IllegalStateException("Loan " + loan.getId() + " has no schedule."));
    }

    private LoanPosition positionOf(Loan loan, Schedule schedule, LocalDate today) {
        return LoanPosition.of(loan, schedule, ledger.findByLoanId(loan.getId()), today);
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
