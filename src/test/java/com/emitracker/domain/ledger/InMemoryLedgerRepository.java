package com.emitracker.domain.ledger;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Test double for {@link LedgerRepository} that behaves like the Postgres one where it matters:
 * a second entry with an existing idempotency key is refused (like the UNIQUE constraint).
 */
public class InMemoryLedgerRepository implements LedgerRepository {

    protected final List<LedgerEntry> entries = new ArrayList<>();

    @Override
    public synchronized void append(LedgerEntry entry) {
        boolean taken = entries.stream().anyMatch(e -> e.idempotencyKey().equals(entry.idempotencyKey()));
        if (taken) {
            throw new IllegalStateException("duplicate idempotency key: " + entry.idempotencyKey());
        }
        entries.add(entry);
    }

    @Override
    public synchronized List<LedgerEntry> findByLoanId(UUID loanId) {
        return entries.stream().filter(e -> e.loanId().equals(loanId)).toList();
    }

    public synchronized int size() {
        return entries.size();
    }
}
