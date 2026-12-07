package com.emitracker.domain.event;

/** The "publish" side of the event bus. Producers depend only on this. */
@FunctionalInterface
public interface EventPublisher {

    void publish(DomainEvent event);

    /** A publisher that drops every event; useful when nobody is listening. */
    static EventPublisher none() {
        return event -> { };
    }
}
