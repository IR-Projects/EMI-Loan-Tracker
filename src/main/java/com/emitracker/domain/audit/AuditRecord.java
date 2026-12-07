package com.emitracker.domain.audit;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/** One line of the audit trail: what happened to which loan, and when. */
public record AuditRecord(UUID loanId, String eventType, String description, LocalDateTime at) {

    public AuditRecord {
        Objects.requireNonNull(loanId, "loanId must not be null");
        Objects.requireNonNull(eventType, "eventType must not be null");
        Objects.requireNonNull(description, "description must not be null");
        Objects.requireNonNull(at, "at must not be null");
    }
}
