package com.emitracker.domain.audit;

import com.emitracker.domain.event.DomainEvent;
import com.emitracker.domain.event.EventBus;

import java.util.Objects;

/**
 * Writes every domain event to the {@link AuditLog}.
 *
 * <p>Because it subscribes to <em>all</em> events, new event types are audited automatically
 * with no change here: nobody has to remember to add an audit call next to new business code.
 */
public final class AuditLogger {

    private final AuditLog log;

    public AuditLogger(AuditLog log) {
        this.log = Objects.requireNonNull(log, "log must not be null");
    }

    public void register(EventBus bus) {
        Objects.requireNonNull(bus, "bus must not be null");
        bus.subscribeAll(this::record);
    }

    private void record(DomainEvent event) {
        log.append(new AuditRecord(event.loanId(), event.type(), event.toString(), event.occurredAt()));
    }
}
