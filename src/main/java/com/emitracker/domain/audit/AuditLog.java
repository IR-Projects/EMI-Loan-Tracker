package com.emitracker.domain.audit;

import java.util.List;
import java.util.UUID;

/** Append-only record of what happened to loans. Records can be added and read, never changed. */
public interface AuditLog {

    void append(AuditRecord record);

    /** The loan's records in the order they were appended. */
    List<AuditRecord> forLoan(UUID loanId);
}
