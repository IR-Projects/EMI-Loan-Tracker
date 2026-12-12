package com.emitracker.application;

import com.emitracker.domain.Loan;
import com.emitracker.domain.Money;
import com.emitracker.domain.ledger.LedgerEntry;
import com.emitracker.domain.ledger.LedgerEntryType;
import com.emitracker.domain.payment.Dues;
import com.emitracker.domain.schedule.Installment;
import com.emitracker.domain.schedule.Schedule;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Where a loan stands on a given day, worked out from its schedule and its ledger. Nothing here
 * is stored: the balance and every installment's status are derived each time (see ADR 0005).
 *
 * <p>Rule: all {@code PAYMENT} entries together are applied first to late fees and then to the
 * installments in order. An installment is paid when it has received its full amount.
 */
public final class LoanPosition {

    public enum InstallmentStatus {
        /** Fully paid. */
        PAID,
        /** Not due yet. */
        WAITING,
        /** Due today or earlier, still inside the grace period. */
        DUE,
        /** Unpaid and the grace period is over. */
        OVERDUE
    }

    public record InstallmentView(
            int number,
            LocalDate dueDate,
            Money principal,
            Money interest,
            Money totalDue,
            Money paid,
            Money remaining,
            Money balanceAfter,
            InstallmentStatus status) {

        public boolean isPartiallyPaid() {
            return paid.isPositive() && remaining.isPositive();
        }
    }

    public record PaymentView(LocalDateTime paidAt, Money amount, String reference) {
    }

    private final LocalDate today;
    private final Currency currency;
    private final Money principal;
    private final List<InstallmentView> installments;
    private final List<PaymentView> payments;
    private final Money feesAccrued;
    private final Money feesPaid;

    private LoanPosition(LocalDate today, Currency currency, Money principal,
                         List<InstallmentView> installments, List<PaymentView> payments,
                         Money feesAccrued, Money feesPaid) {
        this.today = today;
        this.currency = currency;
        this.principal = principal;
        this.installments = List.copyOf(installments);
        this.payments = List.copyOf(payments);
        this.feesAccrued = feesAccrued;
        this.feesPaid = feesPaid;
    }

    public static LoanPosition of(Loan loan, Schedule schedule, List<LedgerEntry> ledger, LocalDate today) {
        Objects.requireNonNull(loan, "loan must not be null");
        Objects.requireNonNull(schedule, "schedule must not be null");
        Objects.requireNonNull(ledger, "ledger must not be null");
        Objects.requireNonNull(today, "today must not be null");

        Currency currency = loan.getPrincipal().currency();
        Money feesAccrued = sum(ledger, LedgerEntryType.FEE_ACCRUAL, currency);
        Money totalPaid = sum(ledger, LedgerEntryType.PAYMENT, currency);
        Money feesPaid = min(totalPaid, feesAccrued);
        Money available = totalPaid.minus(feesPaid);

        List<InstallmentView> views = new ArrayList<>();
        for (Installment installment : schedule.getInstallments()) {
            Money due = installment.totalDue();
            Money paid = min(available, due);
            available = available.minus(paid);
            Money remaining = due.minus(paid);

            InstallmentStatus status;
            if (remaining.isZero()) {
                status = InstallmentStatus.PAID;
            } else if (installment.dueDate().plusDays(loan.getGracePeriodDays()).isBefore(today)) {
                status = InstallmentStatus.OVERDUE;
            } else if (!installment.dueDate().isAfter(today)) {
                status = InstallmentStatus.DUE;
            } else {
                status = InstallmentStatus.WAITING;
            }
            views.add(new InstallmentView(
                    installment.number(), installment.dueDate(), installment.principal(),
                    installment.interest(), due, paid, remaining, installment.balanceAfter(), status));
        }

        List<PaymentView> payments = ledger.stream()
                .filter(e -> e.type() == LedgerEntryType.PAYMENT)
                .sorted(Comparator.comparing(LedgerEntry::timestamp).reversed())
                .map(e -> new PaymentView(e.timestamp(), e.amount(), e.idempotencyKey()))
                .toList();

        return new LoanPosition(today, currency, loan.getPrincipal(), views, payments, feesAccrued, feesPaid);
    }

    // ---- what the screens show ----

    public LocalDate today() {
        return today;
    }

    public List<InstallmentView> installments() {
        return installments;
    }

    /** Newest first. */
    public List<PaymentView> payments() {
        return payments;
    }

    public Money feesOutstanding() {
        return feesAccrued.minus(feesPaid);
    }

    /** Everything still owed: unpaid installment amounts plus unpaid late fees. */
    public Money outstandingTotal() {
        Money total = feesOutstanding();
        for (InstallmentView view : installments) {
            total = total.plus(view.remaining());
        }
        return total;
    }

    /** Principal that has not been repaid yet (the principal parts of unpaid installments). */
    public Money remainingPrincipal() {
        Money total = Money.zero(currency);
        for (InstallmentView view : installments) {
            if (view.status() != InstallmentStatus.PAID) {
                total = total.plus(view.principal());
            }
        }
        return total;
    }

    public Optional<InstallmentView> nextUnpaid() {
        return installments.stream().filter(v -> v.remaining().isPositive()).findFirst();
    }

    public List<InstallmentView> overdueInstallments() {
        return installments.stream().filter(v -> v.status() == InstallmentStatus.OVERDUE).toList();
    }

    public List<Integer> paidInstallmentNumbers() {
        return installments.stream()
                .filter(v -> v.status() == InstallmentStatus.PAID)
                .map(InstallmentView::number)
                .toList();
    }

    /** True when every installment has been paid in full. */
    public boolean isFullySettled() {
        return installments.stream().allMatch(v -> v.status() == InstallmentStatus.PAID);
    }

    public Money principal() {
        return principal;
    }

    /**
     * What the next payment clears, in allocation order: late fees, then the interest and
     * principal still open on the first unpaid installment.
     */
    public Dues dues() {
        Money fees = feesOutstanding();
        Optional<InstallmentView> next = nextUnpaid();
        if (next.isEmpty()) {
            return new Dues(fees, Money.zero(currency), Money.zero(currency));
        }
        InstallmentView view = next.get();
        Money interestAlreadyPaid = min(view.paid(), view.interest());
        Money interestOpen = view.interest().minus(interestAlreadyPaid);
        Money principalOpen = view.remaining().minus(interestOpen);
        return new Dues(fees, interestOpen, principalOpen);
    }

    // ---- helpers ----

    private static Money sum(List<LedgerEntry> ledger, LedgerEntryType type, Currency currency) {
        Money total = Money.zero(currency);
        for (LedgerEntry entry : ledger) {
            if (entry.type() == type) {
                total = total.plus(entry.amount());
            }
        }
        return total;
    }

    private static Money min(Money a, Money b) {
        return a.compareTo(b) <= 0 ? a : b;
    }
}
