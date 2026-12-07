package com.emitracker.domain.payment;

import com.emitracker.domain.event.EventPublisher;
import com.emitracker.domain.event.PaymentRecorded;
import com.emitracker.domain.ledger.LedgerEntry;
import com.emitracker.domain.ledger.LedgerEntryType;
import com.emitracker.domain.ledger.LedgerRepository;
import com.emitracker.domain.ledger.LedgerWriter;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Records a confirmed payment exactly once.
 *
 * <p>Order of work: split the payment first (pure, can fail without side effects), then write
 * it to the ledger under its idempotency key, and only if that write is new, announce it.
 * <ul>
 *   <li><b>Same key, same amount:</b> a retry. Nothing is written, nothing is announced, and
 *       the caller gets {@code DUPLICATE}.</li>
 *   <li><b>Same key, different amount:</b> a conflict, rejected with
 *       {@link IdempotencyConflictException}.</li>
 * </ul>
 * Partial payments need no special case: whatever amount arrives is split in the order fees,
 * interest, principal, and any excess is reported rather than lost.
 *
 * <p>The ledger stores one {@code PAYMENT} entry with the full amount; the split is carried by
 * the {@code PaymentRecorded} event. Storing the split in the ledger itself would need new entry
 * types and is left as future work.
 */
public final class PaymentService {

    private final LedgerRepository ledger;
    private final PaymentAllocator allocator;
    private final EventPublisher events;

    public PaymentService(LedgerRepository ledger, PaymentAllocator allocator, EventPublisher events) {
        this.ledger = Objects.requireNonNull(ledger, "ledger must not be null");
        this.allocator = Objects.requireNonNull(allocator, "allocator must not be null");
        this.events = Objects.requireNonNull(events, "events must not be null");
    }

    public PaymentResult process(PaymentCommand command, Dues dues) {
        Objects.requireNonNull(command, "command must not be null");
        Objects.requireNonNull(dues, "dues must not be null");

        Allocation allocation = allocator.allocate(command.amount(), dues);

        LedgerEntry entry = new LedgerEntry(
                UUID.randomUUID(), command.loanId(), LedgerEntryType.PAYMENT,
                command.amount(), command.paidAt(), command.idempotencyKey());

        Optional<LedgerEntry> existing = LedgerWriter.appendIfAbsent(ledger, entry);
        if (existing.isPresent()) {
            if (!existing.get().amount().equals(command.amount())) {
                throw new IdempotencyConflictException(
                        "idempotency key '" + command.idempotencyKey()
                                + "' was already used for a payment of " + existing.get().amount()
                                + ", not " + command.amount());
            }
            return new PaymentResult(PaymentResult.Status.DUPLICATE, command.amount(), null);
        }

        events.publish(new PaymentRecorded(
                command.loanId(), command.idempotencyKey(), command.amount(),
                allocation.fees(), allocation.interest(), allocation.principal(), allocation.excess(),
                command.paidAt()));
        return new PaymentResult(PaymentResult.Status.RECORDED, command.amount(), allocation);
    }
}
