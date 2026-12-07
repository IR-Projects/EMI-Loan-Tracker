package com.emitracker.domain.event;

import com.emitracker.domain.Money;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A late fee was added to a loan. {@code amount} is only the new part, not the running total. */
public record LateFeeAccrued(UUID loanId, Money amount, LocalDate forDate) implements DomainEvent {

    @Override
    public LocalDateTime occurredAt() {
        return forDate.atStartOfDay();
    }
}
