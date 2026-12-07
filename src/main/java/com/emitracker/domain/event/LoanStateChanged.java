package com.emitracker.domain.event;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A loan moved from one lifecycle state to another.
 *
 * @param trigger the event that caused it, for example {@code GRACE_EXPIRED}
 * @param from    previous state name, for example {@code Due}
 * @param to      new state name, for example {@code Overdue}
 */
public record LoanStateChanged(UUID loanId, String trigger, String from, String to, LocalDate on)
        implements DomainEvent {

    @Override
    public LocalDateTime occurredAt() {
        return on.atStartOfDay();
    }
}
