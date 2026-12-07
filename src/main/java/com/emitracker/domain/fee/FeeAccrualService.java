package com.emitracker.domain.fee;

import com.emitracker.domain.Money;
import com.emitracker.domain.event.EventPublisher;
import com.emitracker.domain.event.LateFeeAccrued;
import com.emitracker.domain.ledger.LedgerEntry;
import com.emitracker.domain.ledger.LedgerEntryType;
import com.emitracker.domain.ledger.LedgerRepository;
import com.emitracker.domain.ledger.LedgerWriter;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Currency;
import java.util.Objects;
import java.util.UUID;

/**
 * Turns a {@link LateFeePolicy} into ledger entries.
 *
 * <p>Each call works out the <em>total</em> fee owed for one installment as of a date, subtracts
 * what the ledger already holds for that installment, and appends only the difference. Two
 * safeguards make the daily scan safe to run more than once:
 * <ul>
 *   <li>the entry's idempotency key is {@code fee:<loan>:<installment>:<date>}, so the same day
 *       can never post twice;</li>
 *   <li>a second run on the same day finds the fee already charged, the difference is zero, and
 *       nothing is written or announced.</li>
 * </ul>
 */
public final class FeeAccrualService {

    private final LedgerRepository ledger;
    private final EventPublisher events;

    public FeeAccrualService(LedgerRepository ledger, EventPublisher events) {
        this.ledger = Objects.requireNonNull(ledger, "ledger must not be null");
        this.events = Objects.requireNonNull(events, "events must not be null");
    }

    /**
     * @param dueDate   due date of the late installment
     * @param graceDays the loan's grace period
     * @param asOf      the day the fee is calculated for
     * @return the amount newly charged (zero if nothing was added)
     */
    public Money accrue(UUID loanId, int installmentNumber, LateFeePolicy policy,
                        Money overdueAmount, LocalDate dueDate, int graceDays, LocalDate asOf) {
        Objects.requireNonNull(loanId, "loanId must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
        Objects.requireNonNull(overdueAmount, "overdueAmount must not be null");
        Objects.requireNonNull(dueDate, "dueDate must not be null");
        Objects.requireNonNull(asOf, "asOf must not be null");
        if (overdueAmount.isNegative()) {
            throw new IllegalArgumentException("overdueAmount must not be negative");
        }
        if (graceDays < 0) {
            throw new IllegalArgumentException("graceDays must not be negative");
        }

        Currency currency = overdueAmount.currency();
        long daysPastGrace = Math.max(0, ChronoUnit.DAYS.between(dueDate.plusDays(graceDays), asOf));
        Money total = policy.totalFee(overdueAmount, (int) Math.min(daysPastGrace, Integer.MAX_VALUE));

        String keyPrefix = "fee:" + loanId + ":" + installmentNumber + ":";
        Money alreadyCharged = ledger.findByLoanId(loanId).stream()
                .filter(e -> e.type() == LedgerEntryType.FEE_ACCRUAL)
                .filter(e -> e.idempotencyKey().startsWith(keyPrefix))
                .map(LedgerEntry::amount)
                .reduce(Money.zero(currency), Money::plus);

        Money newFee = total.minus(alreadyCharged);
        if (!newFee.isPositive()) {
            return Money.zero(currency);
        }

        LedgerEntry entry = new LedgerEntry(
                UUID.randomUUID(), loanId, LedgerEntryType.FEE_ACCRUAL, newFee,
                asOf.atStartOfDay(), keyPrefix + asOf);
        if (LedgerWriter.appendIfAbsent(ledger, entry).isPresent()) {
            return Money.zero(currency);
        }
        events.publish(new LateFeeAccrued(loanId, newFee, asOf));
        return newFee;
    }
}
