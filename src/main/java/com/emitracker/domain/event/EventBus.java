package com.emitracker.domain.event;

import java.util.function.Consumer;

/** A publisher that listeners can also subscribe to (the Observer pattern). */
public interface EventBus extends EventPublisher {

    /** Calls {@code handler} for every published event that is an instance of {@code type}. */
    <T extends DomainEvent> void subscribe(Class<T> type, Consumer<? super T> handler);

    /** Calls {@code handler} for every published event, whatever its type. */
    void subscribeAll(Consumer<? super DomainEvent> handler);
}
