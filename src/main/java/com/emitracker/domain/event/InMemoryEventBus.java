package com.emitracker.domain.event;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * A simple, synchronous, in-process {@link EventBus}.
 *
 * <p>Delivery is isolated: if one subscriber throws, the others still receive the event and
 * the failure is recorded in {@link #getDeliveryFailures()} instead of reaching the publisher.
 * This matters because a broken notification sender must never undo a payment that was
 * already written to the ledger.
 *
 * <p>This is the in-process choice recorded in the architecture decision. Replacing it with a
 * message broker later only needs another {@link EventBus} implementation.
 */
public final class InMemoryEventBus implements EventBus {

    /** An event that one subscriber failed to handle. */
    public record DeliveryFailure(DomainEvent event, Throwable cause) {}

    private record Subscription(Class<? extends DomainEvent> type, Consumer<DomainEvent> handler) {}

    private final List<Subscription> subscriptions = new CopyOnWriteArrayList<>();
    private final List<DeliveryFailure> failures = new CopyOnWriteArrayList<>();

    @Override
    @SuppressWarnings("unchecked")
    public <T extends DomainEvent> void subscribe(Class<T> type, Consumer<? super T> handler) {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(handler, "handler must not be null");
        subscriptions.add(new Subscription(type, event -> ((Consumer<T>) handler).accept(type.cast(event))));
    }

    @Override
    public void subscribeAll(Consumer<? super DomainEvent> handler) {
        subscribe(DomainEvent.class, handler);
    }

    @Override
    public void publish(DomainEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        for (Subscription subscription : subscriptions) {
            if (!subscription.type().isInstance(event)) {
                continue;
            }
            try {
                subscription.handler().accept(event);
            } catch (RuntimeException e) {
                failures.add(new DeliveryFailure(event, e));
            }
        }
    }

    /** Events that a subscriber failed to handle, oldest first. */
    public List<DeliveryFailure> getDeliveryFailures() {
        return Collections.unmodifiableList(new ArrayList<>(failures));
    }
}
