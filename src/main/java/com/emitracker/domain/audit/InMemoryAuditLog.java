package com.emitracker.domain.audit;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** In-memory {@link AuditLog}; a database-backed one can replace it without changing callers. */
public final class InMemoryAuditLog implements AuditLog {

    private final List<AuditRecord> records = new ArrayList<>();

    @Override
    public synchronized void append(AuditRecord record) {
        records.add(java.util.Objects.requireNonNull(record, "record must not be null"));
    }

    @Override
    public synchronized List<AuditRecord> forLoan(UUID loanId) {
        return records.stream().filter(r -> r.loanId().equals(loanId)).toList();
    }
}
