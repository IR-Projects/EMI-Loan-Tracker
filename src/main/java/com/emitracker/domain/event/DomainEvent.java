package com.emitracker.domain.event;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Something that happened in the domain that other parts of the system may care about
 * (a payment arrived, a fee was added, a loan changed state).
 *
 * <p>Events are immutable facts named in the past tense. The code that causes them knows
 * nothing about who listens: notifications and the audit log subscribe on their own.
 */
public interface DomainEvent {

    UUID loanId();

    LocalDateTime occurredAt();

    /** Short name used in the audit log, for example {@code PaymentRecorded}. */
    default String type() {
        return getClass().getSimpleName();
    }
}
